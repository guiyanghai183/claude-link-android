"""Narrow stdio client for resuming existing local Codex threads."""
from __future__ import annotations

import contextlib
import json
import os
from pathlib import Path
import queue
import shutil
import subprocess
import threading
import time
import uuid

MAX_INPUT = 16000
MAX_REPLY = 120000


class ChatError(Exception):
    """A short user-facing error. Never forward raw RPC results or stderr."""


def find_codex():
    resources = os.environ.get("CODEX_ELECTRON_RESOURCES_PATH")
    if resources and (Path(resources) / "codex.exe").is_file():
        return str(Path(resources) / "codex.exe")
    if os.name == "nt":
        # Locate the installed Store package even when launched from Explorer.
        shell = Path(os.environ.get("SystemRoot", r"C:\Windows")) / "System32/WindowsPowerShell/v1.0/powershell.exe"
        with contextlib.suppress(OSError, subprocess.TimeoutExpired):
            result = subprocess.run([str(shell), "-NoProfile", "-NonInteractive", "-Command",
                "[Console]::OutputEncoding=[Text.Encoding]::UTF8; "
                "Get-AppxPackage -Name OpenAI.Codex | Select-Object -First 1 -ExpandProperty InstallLocation"],
                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=8,
                creationflags=subprocess.CREATE_NO_WINDOW)
            root = Path(result.stdout.decode("utf-8-sig", "replace").strip())
            exe = root / "app/resources/codex.exe"
            if root.is_absolute() and exe.is_file():
                return str(exe)
        installed = Path.home() / "AppData/Local/Programs/OpenAI/Codex/bin/codex.exe"
        if installed.is_file():
            return str(installed)
    # Avoid launching a program from an untrusted current directory.
    exe = shutil.which("codex.exe" if os.name == "nt" else "codex",
                       path=os.environ.get("PATH",""))
    if exe and Path(exe).is_absolute() and Path(exe).parent != Path.cwd():
        return exe
    raise ChatError("电脑未找到 Codex，请安装或更新 Codex 桌面版。")


class AppServer:
    def __init__(self, exe):
        self.inbox = queue.Queue(maxsize=512)
        self.number = 0
        self.done = threading.Event()
        self.proc = subprocess.Popen(
            [exe, "app-server", "--listen", "stdio://", "-c", 'sandbox_mode="read-only"',
             "-c", 'approval_policy="on-request"', "-c", 'approvals_reviewer="user"'],
            cwd=str(Path.home()), stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        threading.Thread(target=self._reader, daemon=True).start()

    def _reader(self):
        try:
            for line in self.proc.stdout:
                if self.done.is_set():
                    break
                with contextlib.suppress(ValueError, UnicodeError):
                    obj = json.loads(line)
                    if isinstance(obj,dict):
                        self.inbox.put(obj, timeout=5)
        except (OSError, ValueError, queue.Full):
            pass
        finally:
            self.done.set()

    def send(self, data):
        self.proc.stdin.write((json.dumps(data, ensure_ascii=False)+"\n").encode())
        self.proc.stdin.flush()

    def request(self, method, params):
        self.number += 1
        self.send({"method":method, "params":params, "id":self.number})
        return self.number

    def receive(self):
        try:
            event = self.inbox.get(timeout=.2)
        except queue.Empty:
            if self.done.is_set():
                raise ChatError("电脑上的 Codex 已退出，请检查版本和登录状态。")
            return {}
        if "method" in event and "id" in event:
            # No arbitrary remote RPC dispatch, auto-approval, or forwarded tool input.
            method = event["method"]
            if method in ("item/commandExecution/requestApproval","item/fileChange/requestApproval"):
                self.send({"id":event["id"],"result":{"decision":"decline"}})
            else:
                self.send({"id":event["id"],"error":{"code":-32601,"message":"Unavailable on mobile"}})
        return event

    def call(self, method, params, cancelled, timeout=45):
        if cancelled.is_set():
            raise ChatError("已停止")
        seq = self.request(method,params)
        until = time.monotonic()+timeout
        while time.monotonic() < until:
            if cancelled.is_set():
                raise ChatError("已停止")
            msg = self.receive()
            if msg.get("id") != seq or "method" in msg:
                continue
            if msg.get("error"):
                info = msg["error"].get("data") or {}
                if isinstance(info, dict) and info.get("type") == "modelProviderMismatch":
                    raise ChatError("当前模型服务与原对话不一致，请先在电脑恢复原配置。")
                raise ChatError({
                    "initialize":"无法初始化 Codex，请更新电脑端。",
                    "thread/resume":"无法恢复原对话，请检查电脑上的账号、模型、项目目录及会话占用状态。",
                    "turn/start":"Codex 未接受该消息，请检查原对话状态和登录。",
                    "account/read":"无法核对桌面登录状态，请重新登录 Codex。"
                }.get(method, "Codex 请求失败。"))
            return msg.get("result") or {}
        raise ChatError("等待电脑端 Codex 响应超时，请先刷新原对话。")

    def initialize(self, cancelled):
        self.call("initialize",{"clientInfo":{"name":"claude_link","title":"Claude Link","version":"0.4.2"}},cancelled)
        self.send({"method":"initialized"})

    def close(self):
        with contextlib.suppress(OSError,ValueError):
            self.proc.stdin.close()
        try:
            self.proc.wait(timeout=3)
        except subprocess.TimeoutExpired:
            self.proc.terminate()
            with contextlib.suppress(subprocess.TimeoutExpired):
                self.proc.wait(timeout=2)
        self.done.set()


class Turn:
    def __init__(self, ident, key, text):
        self.ident, self.key, self.prompt = ident, key, text
        self.cancel = threading.Event()
        self.lock = threading.Lock()
        self.state, self.detail, self.text = "running", "正在连接电脑上的 Codex…", ""
        self.turn_id = None

    def update(self, detail, state="running", text=None):
        with self.lock:
            self.detail = detail
            self.state = state
            if text is not None:
                self.text = text[:MAX_REPLY]

    def snapshot(self):
        with self.lock:
            return {"requestId":self.key, "status":self.state, "detail":self.detail,
                    "text":self.text, "prompt":self.prompt, "turnId":self.turn_id}

    def stream(self, rpc):
        until = time.monotonic()+3600
        interrupt = None
        parts = {}
        while time.monotonic() < until:
            if self.cancel.is_set() and interrupt is None:
                interrupt = rpc.request("turn/interrupt",{"threadId":self.ident,"turnId":self.turn_id})
                until = min(until,time.monotonic()+10)
                self.update("正在停止…")
            event = rpc.receive()
            method, params = event.get("method"),event.get("params") or {}
            if params.get("threadId") != self.ident:
                continue
            if method == "turn/completed":
                turn = params["turn"]
                if turn.get("id") != self.turn_id:
                    continue
                status = turn.get("status")
                if status == "interrupted":
                    self.update("已停止","stopped")
                elif status == "completed":
                    self.update("已完成" if self.text else "已完成，请刷新原对话查看记录。","completed")
                else:
                    self.update("Codex 回答失败，请在电脑上查看详情。","failed")
                return
            if params.get("turnId") != self.turn_id:
                continue
            item = params.get("item") or {}
            if method == "item/agentMessage/delta":
                key = params["itemId"]
                parts[key] = (parts.get(key,"")+params.get("delta",""))[:MAX_REPLY]
                self.update("正在回答…",text=parts[key])
            elif method == "item/completed" and item.get("type") == "agentMessage":
                self.update("正在回答…",text=item.get("text") or self.text)
                parts.pop(item.get("id"),None)
            elif method == "item/started":
                label = {"commandExecution":"正在运行命令", "fileChange":"正在处理文件",
                         "webSearch":"正在搜索", "mcpToolCall":"正在调用工具",
                         "reasoning":"正在思考", "agentMessage":"正在回答"}.get(item.get("type"))
                if label:
                    self.update(label+"…")
            elif method and method.endswith("/requestApproval"):
                self.update("需要额外授权的操作已拒绝")
            elif method == "error" and not params.get("willRetry"):
                self.update("Codex 报错，正在等待回合结束…")
        raise ChatError("回应超时，请在电脑端确认当前状态。")

    def run(self, exe, owner, factory=AppServer):
        rpc = None
        try:
            if self.cancel.is_set():
                raise ChatError("已停止")
            rpc = factory(exe)
            rpc.initialize(self.cancel)
            account = rpc.call("account/read",{"refreshToken":False},self.cancel)
            if (account.get("account") or {}).get("type") != "chatgpt":
                raise ChatError("请先在电脑上的 Codex 登录原 ChatGPT 账号。")
            if account.get("userId") and account["userId"] != owner:
                raise ChatError("当前账号与原会话不一致，已停止发送。")
            self.update("正在恢复原对话…")
            result = rpc.call("thread/resume",{"threadId":self.ident,"excludeTurns":True,
                             "sandbox":"read-only","approvalPolicy":"on-request","approvalsReviewer":"user"},self.cancel)
            thread = result.get("thread") or {}
            if thread.get("id") != self.ident or (thread.get("status") or {}).get("type") == "active":
                raise ChatError("原会话正在使用或不可用，请稍后再试。")
            if ((result.get("sandbox") or {}).get("type") != "readOnly" or
                    result.get("sandbox",{}).get("networkAccess",False) or
                    result.get("approvalPolicy") != "on-request" or result.get("approvalsReviewer","user") != "user"):
                raise ChatError("无法验证只读运行权限，本次消息未发送。")
            if self.cancel.is_set():
                raise ChatError("已停止")
            self.update("正在发送…")
            # Wait for the turn ID even when cancelled during submission so we can interrupt it.
            started = rpc.call("turn/start",{"threadId":self.ident,"clientUserMessageId":self.key,
                               "input":[{"type":"text","text":self.prompt}]},threading.Event())
            self.turn_id = started["turn"]["id"]
            self.update("正在思考…")
            self.stream(rpc)
        except ChatError as e:
            self.update(str(e),"stopped" if self.cancel.is_set() else "failed")
        except Exception:
            self.update("电脑端 Codex 连接异常，请刷新记录后再试。","failed")
        finally:
            if rpc:
                rpc.close()


class TurnHub:
    """One in-flight turn per pairing. Retain the last snapshot per thread on reconnect."""
    def __init__(self, exe, factory=AppServer):
        self.exe, self.factory = exe, factory
        self.lock = threading.Lock()
        self.last = {}
        self.seen = {}
        self.remember = None
        self.closed = False

    def handle(self, action, ident, body, owner):
        with self.lock:
            if self.closed:
                raise PermissionError
            turn = self.last.get(ident)
            if action == "status":
                return turn.snapshot() if turn else {"status":"idle"}
            key = body.get("requestId")
            if not isinstance(key,str) or str(uuid.UUID(key)) != key:
                raise ValueError
            if action == "stop":
                if not turn or turn.key != key:
                    raise ChatError("当前回合已变化，请刷新后重试。")
                turn.cancel.set()
                return turn.snapshot()
            text = body.get("text")
            if action != "send" or not isinstance(text,str) or not text.strip() or len(text)>MAX_INPUT:
                raise ValueError
            if key in self.seen:
                if turn and turn.key == key and turn.prompt == text:
                    return turn.snapshot()
                raise ChatError("该消息已经处理，请刷新列表。")
            if any(t.snapshot()["status"] == "running" for t in self.last.values()):
                raise ChatError("电脑正在处理一条手机消息，请等待完成。")
            if self.remember:
                self.remember(key)
            if len(self.seen) >= 2000:
                self.seen.pop(next(iter(self.seen)))
            self.seen[key] = None
            self.last.pop(ident,None)
            if len(self.last) >= 24:
                self.last.pop(next(iter(self.last)))
            turn = self.last[ident] = Turn(ident,key,text)
            threading.Thread(target=turn.run,args=(self.exe,owner,self.factory),daemon=True).start()
            return turn.snapshot()

    def close(self):
        with self.lock:
            self.closed = True
            for turn in self.last.values():
                turn.cancel.set()
