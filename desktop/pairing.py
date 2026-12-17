"""One trusted phone per Windows user. Do not persist bearer tokens or message bodies."""
import base64
import ctypes
import datetime as dt
import hashlib
import json
import os
from pathlib import Path
import secrets
import ssl
import tempfile
from ctypes import wintypes

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID


def dpapi(data, decrypt=False):
    class Blob(ctypes.Structure):
        _fields_ = [("size",wintypes.DWORD),("ptr",ctypes.c_void_p)]

    library = ctypes.WinDLL("crypt32",use_last_error=True)
    function = library.CryptUnprotectData if decrypt else library.CryptProtectData
    function.argtypes = [ctypes.POINTER(Blob),ctypes.c_void_p,ctypes.c_void_p,ctypes.c_void_p,
                         ctypes.c_void_p,wintypes.DWORD,ctypes.POINTER(Blob)]
    function.restype = wintypes.BOOL
    buf = ctypes.create_string_buffer(data)
    src = Blob(len(data),ctypes.addressof(buf))
    out = Blob()
    # CRYPTPROTECT_UI_FORBIDDEN only. Never use LOCAL_MACHINE.
    if not function(ctypes.byref(src),None,None,None,None,1,ctypes.byref(out)):
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        return ctypes.string_at(out.ptr,out.size)
    finally:
        release = ctypes.windll.kernel32.LocalFree
        release.argtypes = [ctypes.c_void_p]
        release.restype = ctypes.c_void_p
        release(out.ptr)


def digest(value):
    return hashlib.sha256(value.encode("ascii")).hexdigest()


class PairStore:
    def __init__(self, path=None, codec=dpapi):
        self.path = path or Path(os.environ["LOCALAPPDATA"]) / "ClaudeLink" / "desktop-pair.bin"
        self.codec = codec
        self.guard = None

    def acquire(self):
        import msvcrt
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.guard = self.path.with_suffix(".lock").open("a+b")
        self.guard.seek(0)
        msvcrt.locking(self.guard.fileno(),msvcrt.LK_NBLCK,1)

    def load(self):
        if not self.path.exists():
            return {}
        state = json.loads(self.codec(self.path.read_bytes(), True))
        if (not isinstance(state,dict) or state.get("version") != 1 or not state.get("key")
                or len(state.get("digest","")) != 64 or not state.get("cert")):
            raise ValueError("Invalid pairing data")
        return state

    def save(self, state):
        data = self.codec(json.dumps(state, separators=(",",":")).encode(),False)
        self.path.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.NamedTemporaryFile(dir=self.path.parent,delete=False) as tmp:
            name = Path(tmp.name)
            tmp.write(data)
            tmp.flush()
            os.fsync(tmp.fileno())
        try:
            os.replace(name,self.path)
        finally:
            name.unlink(missing_ok=True)

    def revoke(self):
        self.path.unlink(missing_ok=True)


def tls_context(ip, state):
    now = dt.datetime.now(dt.timezone.utc)
    if state.get("key"):
        key = serialization.load_der_private_key(base64.b64decode(state["key"]),None)
        cert = x509.load_der_x509_certificate(base64.b64decode(state["cert"]))
    else:
        key = ec.generate_private_key(ec.SECP256R1())
        cert = None

    # Keep the same leaf for older phones. New clients pin the public key
    # after the first QR-verified handshake, including across certificate renewal.
    if (not cert or state.get("host") != str(ip) or
            cert.not_valid_after_utc <= now+dt.timedelta(days=2)):
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,"Claude Link Desktop")])
        cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
                .public_key(key.public_key()).serial_number(x509.random_serial_number())
                .not_valid_before(now-dt.timedelta(minutes=10)).not_valid_after(now+dt.timedelta(days=3650))
                .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ip)]),critical=False)
                .sign(key,hashes.SHA256()))
    state["host"] = str(ip)
    state["key"] = base64.b64encode(key.private_bytes(serialization.Encoding.DER,
                         serialization.PrivateFormat.PKCS8,serialization.NoEncryption())).decode()
    state["cert"] = base64.b64encode(cert.public_bytes(serialization.Encoding.DER)).decode()
    spki = key.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    password = secrets.token_bytes(32).hex().encode()
    with tempfile.TemporaryDirectory() as tmp:
        pem = Path(tmp) / "local.pem"
        pem.write_bytes(cert.public_bytes(serialization.Encoding.PEM) +
                        key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,
                                          serialization.BestAvailableEncryption(password)))
        ctx.load_cert_chain(str(pem),password=password)
    return ctx, cert.fingerprint(hashes.SHA256()).hex(), hashlib.sha256(spki).hexdigest()
