import os
import secrets
import ssl
import threading
import time
import unittest
import uuid

from cryptography.fernet import Fernet, InvalidToken
from pairing import PairStore, dpapi
from desktop_link import DesktopServer, Catalog
from codex_chat import TurnHub, ChatError
import test_desktop


class PairTests(unittest.TestCase):
    def setUp(self):
        self.data = test_desktop.DesktopTests()
        self.data.setUp()
        self.addCleanup(self.data.doCleanups)
        self.path = self.data.path / "phone.bin"
        # Exercise real DPAPI on Windows and an isolated codec on other test hosts.
        cipher = Fernet(Fernet.generate_key())
        self.codec = dpapi if os.name == "nt" else lambda b, decrypt: (cipher.decrypt if decrypt else cipher.encrypt)(b)
        self.store = PairStore(self.path,self.codec)
        self.server = None
        self.addCleanup(self.close)

    def start(self, chat=None):
        self.close()
        self.server = DesktopServer("127.0.0.1",Catalog(self.data.path),{"chatgpt","codex"},
                                    store=PairStore(self.path,self.codec),chat=chat)
        threading.Thread(target=self.server.serve_forever,daemon=True).start()
        return self.server

    def close(self):
        if self.server:
            self.server.stop()
            self.server = None

    def test_restart_after_eight_hours_and_revoke(self):
        first = self.start()
        ticket = first.ticket
        self.assertTrue(first.authorized("Bearer "+ticket, True))
        token = first.pair()["access"]
        self.assertNotIn(token.encode(),self.path.read_bytes())
        self.assertNotIn(token,str(self.store.load()))
        self.assertNotIn(ticket,str(self.store.load()))
        first.ticket_until = time.monotonic()-36000
        self.assertTrue(first.authorized("Bearer "+token))
        self.assertFalse(first.authorized("Bearer "+ticket,True))
        cert = ssl.get_server_certificate(first.server_address,timeout=5)
        second = self.start()
        self.assertEqual(ssl.get_server_certificate(second.server_address,timeout=5),cert)
        self.assertEqual(first.key_pin,second.key_pin)
        self.assertIsNone(second.qr)
        self.assertTrue(second.authorized("Bearer "+token))
        self.assertFalse(second.authorized("Bearer "+ticket,True))
        self.close()
        self.store.revoke()
        third = self.start()
        self.assertIsNotNone(third.qr)
        self.assertNotEqual(first.key_pin,third.key_pin)
        self.assertFalse(third.authorized("Bearer "+token))

    def test_new_address_keeps_the_key(self):
        first = self.start()
        token = first.pair()["access"]
        self.close()
        state = self.store.load()
        state["host"] = "10.0.0.10"
        self.store.save(state)
        second = self.start()
        self.assertEqual(first.key_pin,second.key_pin)
        self.assertNotEqual(first.state["cert"],second.state["cert"])
        self.assertTrue(second.authorized("Bearer "+token))

    def test_corrupt_state_fails_closed(self):
        self.start().pair()
        self.close()
        self.path.write_bytes(secrets.token_bytes(101))
        with self.assertRaises((ValueError,OSError,InvalidToken)):
            self.store.load()

    def test_no_pair_on_expired_ticket(self):
        server = self.start()
        server.ticket_until = 0
        self.assertFalse(server.authorized("Bearer "+server.ticket,True))
        self.assertFalse(self.path.exists())

    def test_new_account_not_shared_after_restart(self):
        self.start().pair()
        self.close()
        db = self.data.db
        db.execute("UPDATE local_thread_catalog SET host_id='new'")
        db.execute("UPDATE local_thread_catalog_hosts SET host_id='new'")
        db.commit()
        result = self.start().catalog.index({"chatgpt"})
        self.assertFalse(result["threads"])
        self.assertTrue(result["notes"])

    def test_send_replay_cannot_launch_new_turn_after_restart(self):
        server = self.start(TurnHub("test"))
        server.pair()
        key = str(uuid.uuid4())
        server.remember_request(key)
        other = self.start(TurnHub("test"))
        with self.assertRaises(ChatError):
            other.chat.handle("send",self.data.ident,{"requestId":key,"text":"duplicate"},"u")
