import hashlib
import http.client
import json
from pathlib import Path
import sqlite3
import ssl
import tempfile
import threading
import unittest
import uuid
import zstandard

from desktop_link import Catalog, DesktopServer, valid_address, parse_port, DEFAULT_PORT


class DesktopTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.path = Path(tmp.name)
        self.catalog = Catalog(self.path)
        self.ident = str(uuid.uuid4())
        self.cloud = str(uuid.uuid4())
        (self.path / "sqlite").mkdir()
        self.db = sqlite3.connect(self.path / "sqlite" / "codex.db")
        self.addCleanup(self.db.close)
        self.db.executescript("""
          CREATE TABLE local_thread_catalog_hosts(host_id,host_kind);
          INSERT INTO local_thread_catalog_hosts VALUES('device','chatgpt');
          CREATE TABLE local_thread_catalog(host_id,thread_id,source_kind,missing_candidate,display_title,source_updated_at);
        """)
        self.db.execute("INSERT INTO local_thread_catalog VALUES('device',?,'chatgpt',0,'title',10)", (self.cloud,))
        self.db.commit()
        self.sessions = self.path / 'sessions'
        self.sessions.mkdir()
        self.log = self.sessions / ("rollout-" + self.ident + ".jsonl")
        state = sqlite3.connect(self.path / 'state_5.sqlite')
        self.addCleanup(state.close)
        state.execute("CREATE TABLE threads(id,source,originator,archived,creator_account_id,creator_user_id,title,name,updated_at,rollout_path)")
        for source,account,archive,ident in [('vscode','a',0,self.ident),('vscode',None,0,str(uuid.uuid4())),
                                             ('exec','a',0,str(uuid.uuid4())),('vscode','a',1,str(uuid.uuid4()))]:
            state.execute("INSERT INTO threads VALUES(?,?,'codex_work_desktop',?,?,'u','headline','',5,?)",
                          (ident,source,archive,account,str(self.log)))
        state.commit()
        self.items = sqlite3.connect(self.path / "thread_history_1.sqlite")
        self.addCleanup(self.items.close)
        self.items.execute("CREATE TABLE thread_items(thread_id,rollout_ordinal,item_type,item_json)")

    def test_vpn_address_and_port(self):
        for ip in ["10.1.2.3","172.16.1.1","192.168.0.2","100.64.0.1","100.127.255.254"]:
            self.assertTrue(valid_address(ip))
        for ip in ["100.63.255.255","100.128.0.0","0.0.0.0","127.0.0.1","8.8.8.8"]:
            self.assertFalse(valid_address(ip))
        self.assertEqual(parse_port("18766"),DEFAULT_PORT)
        for invalid in ("0","-1","80","65536","abc"):
            with self.assertRaises(ValueError):
                parse_port(invalid)

    def test_scope(self):
        data = self.catalog.index({"chatgpt","codex"})
        self.assertEqual([r["id"] for r in data["threads"]],[self.cloud,self.ident])
        self.assertEqual(len(self.catalog.index({"codex"})["threads"]),1)
        self.db.execute("INSERT INTO local_thread_catalog_hosts VALUES('other','chatgpt')")
        self.db.execute("INSERT INTO local_thread_catalog VALUES('other',?,'chatgpt',0,'other',10)",(str(uuid.uuid4()),))
        self.db.commit()
        self.assertEqual(self.catalog.index({"chatgpt"})["threads"],[])
        self.db.execute("DELETE FROM local_thread_catalog WHERE host_id='device'")
        self.db.commit()
        self.assertEqual(self.catalog.index({"chatgpt"})["threads"],[])

    def test_visible_text_and_pagination(self):
        items = [{"type":"userMessage","content":[{"type":"text","text":"hello"},{"type":"image","text":"skip"}]},
                 {"type":"reasoning","text":"skip"},{"type":"agentMessage","phase":"commentary","text":"skip"}]
        items.extend({"type":"agentMessage","phase":"final_answer","text":str(i)} for i in range(41))
        for i, item in enumerate(items):
            self.items.execute("INSERT INTO thread_items VALUES(?,?,?,?)",(self.ident,i,item['type'],json.dumps(item)))
        self.items.commit()
        page = self.catalog.messages(self.ident)
        self.assertEqual(page["next"],40)
        self.assertEqual(page["messages"][-1]["text"],"40")
        earlier = self.catalog.messages(self.ident,40)
        self.assertEqual([m["text"] for m in earlier["messages"]],["hello","0"])
        self.assertIsNone(earlier["next"])
        with self.assertRaises(KeyError):
            self.catalog.messages(self.cloud)

    def test_log_second_page(self):
        rows = [{"type":"session_meta","payload":{"id":self.ident}}]
        rows.extend({"type":"event_msg","payload":{"type":"user_message","message":str(i)}} for i in range(43))
        Path(str(self.log)+'.zst').write_bytes(zstandard.ZstdCompressor().compress(
            b'\n'.join(json.dumps(row).encode() for row in rows)))
        first = self.catalog.messages(self.ident)
        older = self.catalog.messages(self.ident, first["next"])
        self.assertEqual([m["text"] for m in older["messages"]+first["messages"]], list(map(str,range(43))))
        self.assertIsNone(older["next"])

    def test_compressed_fallback(self):
        rows = [{"type":"session_meta","payload":{"id":self.ident}},
                {"type":"event_msg","payload":{"type":"user_message","message":"start"}},
                {"type":"event_msg","payload":{"type":"agent_message","phase":"final_answer","message":"end"}}]
        Path(str(self.log)+'.zst').write_bytes(zstandard.ZstdCompressor().compress(
            '\n'.join(map(json.dumps,rows)).encode()))
        self.assertEqual([m["text"] for m in self.catalog.messages(self.ident)["messages"]],["start","end"])

    def test_export_visibility_and_scope(self):
        import zipfile
        from chat_export import load_export
        def node(parent,text,role="assistant",hidden=False):
            return {"parent":parent,"message":{"author":{"role":role},
                    "metadata":{"is_visually_hidden_from_conversation":hidden},
                    "content":{"content_type":"text","parts":[text]}}}
        rows = [{"conversation_id":self.cloud,"current_node":"end","mapping":{
            "start":node(None,"question","user"),"hidden":node("start","private",hidden=True),
            "alternate":node("start","discard"),"end":node("hidden","answer")}}]
        rows.append(dict(rows[0],conversation_id=str(uuid.uuid4())))
        path = self.path / "export.zip"
        with zipfile.ZipFile(path,"w") as z:
            z.writestr("conversations-001.json",json.dumps(rows))
            z.writestr("ignore.json","not json")
        self.catalog.export = load_export(path,{self.cloud})
        self.assertEqual(list(self.catalog.export),[self.cloud])
        self.assertTrue(self.catalog.index({"chatgpt"})["threads"][0]["readable"])
        data=self.catalog.messages(self.cloud,kind="chatgpt")
        self.assertEqual([m["text"] for m in data["messages"]],["question","answer"])

    def test_pairing_and_access(self):
        server = DesktopServer('127.0.0.1',self.catalog,{"chatgpt"})
        threading.Thread(target=server.serve_forever,daemon=True).start()
        self.addCleanup(server.stop)
        pem = ssl.get_server_certificate(server.server_address, timeout=5)
        self.assertEqual(hashlib.sha256(ssl.PEM_cert_to_DER_cert(pem)).hexdigest(),server.qr.split('/')[-2])
        ctx = ssl.create_default_context(cadata=pem)
        def request(path,token):
            c = http.client.HTTPSConnection(*server.server_address,timeout=5,context=ctx)
            try:
                c.request("POST",path,headers={"Authorization":"Bearer "+token})
                res = c.getresponse()
                return res.status,json.loads(res.read())
            finally:
                c.close()
        initial = server.ticket
        self.assertEqual(request('/threads',initial)[0],401)
        status, body = request('/pair',initial)
        self.assertEqual(status,200)
        self.assertEqual(request('/pair',initial)[0],401)
        token = body['access']
        self.assertEqual(request('/threads',token)[1]['threads'][0]['id'], self.cloud)
        self.assertEqual(request('/codex/'+self.ident+'/0',token)[0],404)
        server.ticket_until = 0
        self.assertEqual(request('/threads',token)[0],200)
        self.assertEqual(request('/threads',initial)[0],401)
