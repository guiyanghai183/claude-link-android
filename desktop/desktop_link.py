"""Temporary, QR-paired Claude Link desktop companion."""
import datetime as dt
import ipaddress
import json
import re
import secrets
import socket
import ssl
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import qrcode
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID

from history import Catalog, UUID
from chat_export import load_export
from codex_chat import TurnHub, ChatError, find_codex

LAN = [ipaddress.ip_network(prefix) for prefix in ("192.168.0.0/16","172.16.0.0/12","10.0.0.0/8","100.64.0.0/10")]
DEFAULT_PORT = 18766


def valid_address(host):
    ip = ipaddress.IPv4Address(host)
    return any(ip in net for net in LAN)


def parse_port(raw):
    port = int(raw)
    if not 1024 <= port <= 65535:
        raise ValueError("端口需在 1024 到 65535 之间")
    return port


def tls_context(ip):
    key = ec.generate_private_key(ec.SECP256R1())
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Claude Link Desktop")])
    now = dt.datetime.now(dt.timezone.utc)
    cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
            .public_key(key.public_key()).serial_number(x509.random_serial_number())
            .not_valid_before(now-dt.timedelta(minutes=10)).not_valid_after(now+dt.timedelta(hours=12))
            .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ip)]), critical=False)
            .sign(key, hashes.SHA256()))
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    with tempfile.TemporaryDirectory() as tmp:
        pem = Path(tmp) / "local.pem"
        pem.write_bytes(cert.public_bytes(serialization.Encoding.PEM) +
                        key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,
                                          serialization.NoEncryption()))
        ctx.load_cert_chain(str(pem))
    return ctx, cert.fingerprint(hashes.SHA256()).hex()


class DesktopServer(ThreadingHTTPServer):
    allow_reuse_address = False
    daemon_threads = True

    def __init__(self, host, catalog, sources, port=0, chat=None):
        ip = ipaddress.ip_address(host)
        if not (ip.is_loopback or valid_address(host)):
            raise ValueError("请选择局域网 IPv4 地址")
        self.catalog, self.sources = catalog, sources
        self.chat = chat if 'codex' in sources else None
        self.lock = threading.Lock()
        self.ticket = secrets.token_hex(32)
        self.access = None
        self.expires = time.monotonic() + 300
        self.ctx, pin = tls_context(ip)
        super().__init__((host, parse_port(port) if port else 0), Handler)
        self.qr = f"claudelink://desktop/v1/{host}/{self.server_port}/{pin}/{self.ticket}"

    def get_request(self):
        sock, addr = super().get_request()
        sock.settimeout(8)
        return self.ctx.wrap_socket(sock, server_side=True, do_handshake_on_connect=False), addr

    def handle_error(self, request, client_address):
        # Avoid logging paths, tokens or conversation data.
        pass

    def stop(self):
        with self.lock:
            self.ticket = self.access = None
            self.expires = 0
        if self.chat:
            self.chat.close()
        self.shutdown()
        self.server_close()


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, code, value):
        body = json.dumps(value, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type","application/json; charset=utf-8")
        self.send_header("Content-Length",str(len(body)))
        self.send_header("Cache-Control","no-store")
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        server = self.server
        auth = self.headers.get("Authorization", "")
        with server.lock:
            token = server.ticket if self.path == "/pair" else server.access
            if (not token or time.monotonic() >= server.expires or not auth.isascii()
                    or not secrets.compare_digest(auth, "Bearer " + token)):
                return self.reply(401, {})
            if self.path == "/pair":
                server.access = secrets.token_hex(32)
                server.ticket = None
                server.expires = time.monotonic() + 8*3600
                return self.reply(200, {"access":server.access})
        try:
            if self.path == "/threads":
                result = server.catalog.index(server.sources)
                result["codexChat"] = server.chat is not None
                return self.reply(200, result)
            action = re.fullmatch(r"/codex/([0-9a-f-]{36})/(send|status|stop)", self.path)
            if action and UUID.fullmatch(action[1]):
                if not server.chat:
                    return self.reply(403, {})
                length = int(self.headers.get("Content-Length", 0))
                if not 0 <= length <= 68000 or self.headers.get("Transfer-Encoding"):
                    return self.reply(400,{})
                body = json.loads(self.rfile.read(length)) if length else {}
                if not isinstance(body,dict):
                    return self.reply(400,{})
                if action[1] not in server.catalog.local():
                    return self.reply(404,{})
                owner = server.catalog.accounts["codex"][1]
                with server.lock:
                    if not server.access or time.monotonic() >= server.expires:
                        return self.reply(401,{})
                    result = server.chat.handle(action[2], action[1], body, owner)
                return self.reply(200,result)
            m = re.fullmatch(r"/(codex|chatgpt)/([0-9a-f-]{36})/([0-9]{1,4})", self.path)
            if m and m[1] in server.sources and UUID.fullmatch(m[2]):
                return self.reply(200, server.catalog.messages(m[2], int(m[3]), m[1]))
            self.reply(404, {})
        except ChatError as e:
            self.reply(409, {"error": str(e)})
        except PermissionError:
            self.reply(403, {})
        except (ValueError,TypeError):
            self.reply(400,{})
        except KeyError:
            self.reply(404, {})
        except Exception:
            self.reply(503, {})


def main():
    import tkinter as tk
    from tkinter import ttk, messagebox, filedialog
    window = tk.Tk()
    window.title("Claude Link · 桌面对话")
    window.configure(bg="#f2f2f7")
    window.resizable(False, False)
    panel = tk.Frame(window, bg="#ffffff", padx=24, pady=16)
    panel.pack(padx=16, pady=16)
    def label(text, size=10, bold=False):
        widget = tk.Label(panel,text=text,font=("Microsoft YaHei UI",size,"bold" if bold else "normal"),
                          bg="white",fg="#1c1c1e" if bold else "#53535c",justify="left")
        widget.pack(anchor="w",pady=4)
        return widget
    label("桌面对话", 18, True)
    label("选择手机通过局域网或 VPN 可访问的电脑地址和 TCP 端口。")
    addresses = list(dict.fromkeys(a[4][0] for a in socket.getaddrinfo(socket.gethostname(),None,socket.AF_INET)
                                   if valid_address(a[4][0])))
    endpoint = tk.Frame(panel,bg="white")
    endpoint.pack(fill="x",pady=6)
    host = ttk.Combobox(endpoint,values=addresses,font=("Segoe UI",11),width=19)
    port = ttk.Entry(endpoint,width=7,font=("Segoe UI",11))
    port.insert(0,str(DEFAULT_PORT))
    if addresses:
        host.current(0)
    host.pack(side="left",fill="x",expand=True)
    tk.Label(endpoint,text=" : ",bg="white").pack(side="left")
    port.pack(side="left")
    choices = {"chatgpt":tk.BooleanVar(value=True), "codex":tk.BooleanVar(value=True)}
    checks = [port]
    for kind, text in [("chatgpt","ChatGPT · 标题、时间与原对话链接"),
                       ("codex","Codex · 标题、时间与可用的对话正文")]:
        box = tk.Checkbutton(panel,text=text,variable=choices[kind],bg="white",font=("Microsoft YaHei UI",10))
        box.pack(anchor="w")
        checks.append(box)
    allow_chat = tk.BooleanVar(value=False)
    chat_box = tk.Checkbutton(panel, text="允许已配对手机在本机 Codex 原对话中发送消息",
                              variable=allow_chat, bg="white", font=("Microsoft YaHei UI",10))
    chat_box.pack(anchor="w")
    checks.append(chat_box)
    catalog = Catalog(Path.home()/".codex")
    def choose_export():
        if catalog.export:
            catalog.export = {}
            export_button.configure(text="可选 · 载入 ChatGPT 导出文件以查看正文")
            return
        selected = filedialog.askopenfilename(filetypes=[("ChatGPT 导出文件","*.json *.zip")])
        if not selected:
            return
        try:
            catalog.export = load_export(selected,{item["id"] for item in catalog.cloud()})
            choices["chatgpt"].set(True)
            export_button.configure(text=f"已载入 {len(catalog.export)} 条匹配正文 · 点击移除")
        except Exception:
            messagebox.showerror("无法载入","请选择匹配本机账号的导出 ZIP 或 conversations JSON。对话数据上限为 256 MB。")
    export_button = ttk.Button(panel,text="可选 · 载入 ChatGPT 导出文件以查看正文",command=choose_export)
    export_button.pack(fill="x",pady=4)
    checks.append(export_button)
    canvas = tk.Canvas(panel,width=300,height=300,bg="white",highlightthickness=0)
    canvas.pack()
    status = label("仅在点击开启后共享。请勿转发二维码。")
    link = None
    def close():
        nonlocal link
        if link:
            link.stop()
        allow_chat.set(False)
        link = None
        canvas.delete("all")
        for w in [host,*checks]:
            w.configure(state="normal")
        button.configure(text="开启配对")
        status.configure(text="共享已停止，之前的二维码和连接已失效。")
    def toggle():
        nonlocal link
        if link:
            close()
            return
        sources = {k for k,v in choices.items() if v.get()}
        if not sources:
            return messagebox.showinfo("选择来源","请至少选择一种记录。")
        chat = None
        if allow_chat.get():
            if "codex" not in sources:
                return messagebox.showinfo("选择来源","请同时勾选 Codex 对话。")
            if not messagebox.askokcancel("允许手机续聊？",
                    "配对手机可以向本机可用的 Codex 原会话发送消息，使用电脑登录账号的额度。"
                    "Codex 以只读沙箱启动，可能读取电脑文件、调用已配置的工具。"
                    "需要额外授权的请求会被拒绝。只向自己的手机展示配对码。"):
                return
            try:
                chat = TurnHub(find_codex())
            except ChatError as e:
                return messagebox.showerror("Codex 不可用",str(e))
        try:
            address = host.get().strip()
            if not valid_address(address):
                raise ValueError
            link = DesktopServer(address, catalog, sources, parse_port(port.get().strip()), chat=chat)
        except (ValueError,OSError):
            return messagebox.showerror("无法连接","请选择本机的内网或 VPN IPv4 地址，确认端口在 1024 到 65535 之间且未被占用。")
        threading.Thread(target=link.serve_forever,daemon=True).start()
        for w in [host,*checks]:
            w.configure(state="disabled")
        code = qrcode.QRCode(border=4)
        code.add_data(link.qr)
        pixels = code.get_matrix()
        scale = 300//len(pixels)
        start = (300-scale*len(pixels))//2
        for y, row in enumerate(pixels):
            for x, cell in enumerate(row):
                if cell:
                    a,b = start+x*scale,start+y*scale
                    canvas.create_rectangle(a,b,a+scale,b+scale,fill="black",width=0)
        button.configure(text="停止共享")
        tick(link)
    def tick(server):
        if server is not link:
            return
        seconds = int(link.expires-time.monotonic())
        if seconds < 1:
            close()
            return
        if link.access:
            canvas.delete("all")
            canvas.create_text(150,150,text="已连接 · 可续聊" if link.chat else "已连接 · 只读",fill="#007aff",font=("Microsoft YaHei UI",18,"bold"))
            status.configure(text=f"剩余 {seconds//60} 分钟。关闭窗口即停止共享。")
        else:
            status.configure(text=f"在手机「桌面对话」扫码，{seconds} 秒内有效。")
        window.after(1000,lambda: tick(server))
    button = tk.Button(panel,text="开启配对",command=toggle,bg="#0066d6",fg="white",relief="flat",
                       font=("Microsoft YaHei UI",11,"bold"),pady=8)
    button.pack(fill="x",pady=6)
    window.protocol("WM_DELETE_WINDOW",lambda:(close(),window.destroy()))
    window.mainloop()


if __name__ == "__main__":
    import sys
    if "--self-test" in sys.argv:
        import tkinter as tk
        import zstandard
        from codex_chat import AppServer
        window = tk.Tk()
        window.withdraw()
        server = DesktopServer("127.0.0.1",Catalog(Path.cwd()),set())
        qr = qrcode.QRCode()
        qr.add_data(server.qr)
        assert qr.get_matrix()
        server.server_close()
        window.destroy()
    else:
        main()
