import http.client
import json
import queue
import ssl
import threading
import time
import unittest
import uuid
from codex_chat import ChatError, TurnHub
from desktop_link import DesktopServer
import test_desktop


class FakeRPC:
    def __init__(self):
        self.events = queue.Queue()
        self.started = threading.Event()
        self.calls = []
        self.mode = "readOnly"
        self.user = "u"
        self.busy = False

    def initialize(self,cancelled):
        pass

    def call(self, method, params, cancelled):
        self.calls.append((method,params))
        if method == "account/read":
            return {"account":{"type":"chatgpt"},"userId":self.user}
        if method == "thread/resume":
            self.thread = params["threadId"]
            return {"thread":{"id":self.thread,"status":{"type":"active" if self.busy else "idle"}},
                    "sandbox":{"type":self.mode},"approvalPolicy":"on-request","approvalsReviewer":"user"}
        if method == "turn/start":
            self.started.set()
            return {"turn":{"id":"turn-1"}}
        raise AssertionError(method)

    def request(self, method, params):
        if method != "turn/interrupt" or params != {"threadId":self.thread,"turnId":"turn-1"}:
            raise AssertionError(method)
        self.complete("interrupted")
        return 4

    def receive(self):
        try:
            return self.events.get(timeout=.05)
        except queue.Empty:
            return {}

    def emit(self, method,**data):
        self.events.put({"method":method,"params":{"threadId":self.thread,"turnId":"turn-1",**data}})

    def complete(self,status="completed"):
        self.emit("turn/completed",turn={"id":"turn-1","status":status})

    def close(self):
        pass


class ChatTests(unittest.TestCase):
    def setUp(self):
        fixture = test_desktop.DesktopTests()
        fixture.setUp()
        self.addCleanup(fixture.doCleanups)
        self.ident = fixture.ident
        self.rpc = FakeRPC()
        self.hub = TurnHub("test", lambda exe:self.rpc)
        self.server = DesktopServer("127.0.0.1",fixture.catalog,{"codex"},chat=self.hub)
        threading.Thread(target=self.server.serve_forever,daemon=True).start()
        self.addCleanup(self.server.stop)
        pem = ssl.get_server_certificate(self.server.server_address,timeout=5)
        self.ctx = ssl.create_default_context(cadata=pem)
        self.token = self.server.ticket
        self.token = self.post("/pair")[1]["access"]
        self.data = {"requestId":str(uuid.uuid4()),"text":"继续上文"}
        self.path = "/codex/" + self.ident + "/"

    def post(self,path,body=None):
        c = http.client.HTTPSConnection(*self.server.server_address,timeout=4,context=self.ctx)
        try:
            c.request("POST",path,None if body is None else json.dumps(body).encode(),
                      {"Authorization":"Bearer "+self.token})
            response = c.getresponse()
            return response.status,json.loads(response.read())
        finally:
            c.close()

    def wait(self, key, value):
        until = time.monotonic()+3
        while time.monotonic()<until:
            status, data = self.post(self.path+"status")
            if status == 200 and data.get(key)==value:
                return data
            time.sleep(.02)
        self.fail("expected "+str(value))

    def test_send_stream_resume_and_replay(self):
        self.assertTrue(self.post("/threads")[1]["codexChat"])
        self.assertEqual(self.post(self.path+"send",self.data)[0],200)
        self.assertTrue(self.rpc.started.wait(2))
        self.assertEqual(self.rpc.calls[-1][1]["threadId"],self.ident)
        self.assertEqual(self.rpc.calls[-1][1]["input"][0]["text"],self.data["text"])
        self.rpc.emit("item/agentMessage/delta",itemId="1",delta="第一")
        self.wait("text","第一")
        self.rpc.emit("item/agentMessage/delta",turnId="other",itemId="1",delta="wrong")
        self.rpc.emit("item/agentMessage/delta",itemId="1",delta="句")
        self.wait("text","第一句")
        self.rpc.emit("item/started",item={"type":"commandExecution","command":"not shown"})
        self.wait("detail","正在运行命令…")
        self.rpc.complete()
        self.assertEqual(self.wait("status","completed")["text"],"第一句")
        self.assertEqual(self.post(self.path+"send",self.data)[1]["status"],"completed")
        self.assertEqual(sum(method=="turn/start" for method,_ in self.rpc.calls),1)

    def test_same_id_rejects_changed_input_and_stop_matches_turn(self):
        self.post(self.path+"send",self.data)
        self.assertTrue(self.rpc.started.wait(2))
        self.assertEqual(self.post(self.path+"send",dict(self.data,text="changed"))[0],409)
        wrong = dict(self.data,requestId=str(uuid.uuid4()))
        self.assertEqual(self.post(self.path+"send",wrong)[0],409)
        self.assertEqual(self.post(self.path+"stop",wrong)[0],409)
        self.assertEqual(self.post(self.path+"stop",self.data)[0],200)
        self.wait("status","stopped")

    def test_readonly_pair_unknown_session_oversize_and_foreign_kind(self):
        self.assertEqual(self.post("/chatgpt/"+self.ident+"/send",self.data)[0],404)
        self.assertEqual(self.post("/codex/"+str(uuid.uuid4())+"/send",self.data)[0],404)
        self.assertEqual(self.post(self.path+"send",dict(self.data,text="a"*16001))[0],400)
        self.server.chat = None
        self.assertFalse(self.post("/threads")[1]["codexChat"])
        self.assertEqual(self.post(self.path+"send",self.data)[0],403)
        self.assertFalse(self.rpc.calls)

    def test_wrong_user(self):
        self.rpc.user = "foreign"
        self.post(self.path+"send",self.data)
        self.wait("status","failed")
        self.assertFalse(self.rpc.started.is_set())

    def test_unsafe_policy(self):
        self.rpc.mode = "dangerFullAccess"
        self.post(self.path+"send",self.data)
        self.wait("status","failed")
        self.assertFalse(self.rpc.started.is_set())

    def test_busy_desktop(self):
        self.rpc.busy = True
        self.post(self.path+"send",self.data)
        self.wait("status","failed")
        self.assertFalse(self.rpc.started.is_set())
