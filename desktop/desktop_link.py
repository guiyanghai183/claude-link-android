"""QR-paired Claude Link desktop companion."""
import ipaddress
import json
import re
import secrets
import socket
import ssl
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from desktop_view import DesktopView, prepare_screen
from pairing import PairStore, digest, tls_context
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


class DesktopServer(ThreadingHTTPServer):
    allow_reuse_address = False
    daemon_threads = True

    def __init__(self, host, catalog, sources, port=0, chat=None, store=None):
        ip = ipaddress.ip_address(host)
        if not (ip.is_loopback or valid_address(host)):
            raise ValueError("请选择局域网 IPv4 地址")
        self.catalog, self.sources = catalog, sources
        self.chat = chat if 'codex' in sources else None
        self.store = store
        self.state = store.load() if store else {}
        self.lock = threading.Lock()
        self.access = self.state.get("digest")
        self.ticket = None if self.access else secrets.token_hex(32)
        self.ticket_until = time.monotonic() + 300
        self.last_seen = None
        self.problem = None
        if self.store:
            # Restore account boundaries before accepting the first request.
            self.catalog.accounts.update({k:tuple(v) for k,v in self.state.get("accounts",{}).items()})
            self.catalog.index(sources)
            for kind in sources:
                # An empty, unavailable or ambiguous source must not be claimed
                # later by a different account during unattended reconnection.
                self.catalog.accounts.setdefault(kind, ())
        self.ctx, pin, self.key_pin = tls_context(ip, self.state)
        super().__init__((host, parse_port(port) if port else 0), Handler)
        self.qr = f"claudelink://desktop/v1/{host}/{self.server_port}/{pin}/{self.ticket}" if self.ticket else None
        if self.store:
            self.state.update(version=1,port=self.server_port,sources=sorted(sources),
                              allow_chat=bool(self.chat),accounts=dict(self.catalog.accounts),paused=False)
            if self.access:
                try:
                    self.store.save(self.state)
                except Exception:
                    self.server_close()
                    raise
            if self.chat:
                self.chat.remember = self.remember_request
                self.chat.seen.update(dict.fromkeys(self.state.get("recent",[])))

    def remember_request(self, key):
        # Called synchronously before a turn starts, under the server lock.
        self.state["recent"] = (self.state.get("recent", []) + [key])[-256:]
        self.store.save(self.state)

    def pair(self):
        secret = secrets.token_hex(32)
        checksum = digest(secret)
        if self.store:
            self.state["digest"] = checksum
            self.store.save(self.state)
        self.access = checksum
        self.ticket = self.qr = None
        self.last_seen = time.monotonic()
        return {"access":secret, "persistent":bool(self.store), "keyPin":self.key_pin}

    def authorized(self, auth, pairing=False):
        if not re.fullmatch(r"Bearer [0-9a-f]{64}",auth):
            return False
        value = auth[7:]
        if pairing:
            return bool(self.ticket and time.monotonic()<self.ticket_until
                        and secrets.compare_digest(value,self.ticket))
        return bool(self.access and secrets.compare_digest(digest(value),self.access))

    def get_request(self):
        sock, addr = super().get_request()
        sock.settimeout(8)
        return self.ctx.wrap_socket(sock, server_side=True, do_handshake_on_connect=False), addr

    def handle_error(self, request, client_address):
        # Avoid logging paths, tokens or conversation data.
        pass

    def stop(self):
        with self.lock:
            self.ticket = self.access = self.qr = None
            self.ticket_until = 0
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
            if not server.authorized(auth, self.path == "/pair"):
                return self.reply(401, {})
            if self.path == "/pair":
                try:
                    result = server.pair()
                except (OSError, ValueError):
                    server.problem = "未能加密保存配对，请检查 Windows 账户和磁盘权限。"
                    return self.reply(503,{})
            else:
                server.last_seen = time.monotonic()
        if self.path == "/pair":
            return self.reply(200,result)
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
                    if not server.authorized(auth):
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
    from tkinter import messagebox, filedialog
    prepare_screen()
    window = tk.Tk()
    try:
        local = socket.getaddrinfo(socket.gethostname(),None,socket.AF_INET)
    except OSError:
        local = []
    addresses = list(dict.fromkeys(a[4][0] for a in local if valid_address(a[4][0])))
    view = DesktopView(window,addresses)
    host,port = view.host,view.port
    port.insert(0,str(DEFAULT_PORT))
    choices,allow_chat = view.choices,view.allow_chat
    export_button,status = view.export_button,view.status
    store = PairStore()
    try:
        store.acquire()
    except OSError:
        messagebox.showerror("无法打开","请检查 Claude Link Desktop 是否已运行，以及本地应用目录是否可写。")
        window.destroy()
        return
    try:
        saved = store.load()
    except (OSError,ValueError,TypeError):
        if not messagebox.askyesno("无法读取配对","无法解密之前的配对。是否清除这台电脑的配对记录并重新扫码？"):
            window.destroy()
            return
        store.revoke()
        saved = {}
    if saved:
        host.set(saved["host"])
        port.delete(0,"end")
        port.insert(0,str(saved["port"]))
        for kind, choice in choices.items():
            choice.set(kind in saved["sources"])
        allow_chat.set(saved["allow_chat"])
    catalog = Catalog(Path.home()/".codex")
    def choose_export():
        if catalog.export:
            catalog.export = {}
            export_button.configure(text="导入 ChatGPT 正文")
            return
        selected = filedialog.askopenfilename(filetypes=[("ChatGPT 导出文件","*.json *.zip")])
        if not selected:
            return
        try:
            catalog.export = load_export(selected,{item["id"] for item in catalog.cloud()})
            choices["chatgpt"].set(True)
            export_button.configure(text=f"移除正文（{len(catalog.export)} 条）")
        except Exception:
            messagebox.showerror("无法载入","请选择匹配本机账号的导出 ZIP 或 conversations JSON。对话数据上限为 256 MB。")
    export_button.configure(command=choose_export)
    link = None

    def idle():
        view.show("paused" if saved else "ready")

    def close(pause=False):
        nonlocal link,saved
        if link:
            old = link
            link = None
            old.stop()
            if old.state.get("digest") and store.path.exists():
                saved = old.state
                if pause:
                    saved["paused"] = True
                    try:
                        store.save(saved)
                    except OSError:
                        messagebox.showwarning("共享已停止","无法保存暂停设置，下次打开工具时可能恢复共享。")
        idle()

    def revoke():
        nonlocal saved,catalog
        if not messagebox.askyesno("解除配对？","原手机将无法再读取对话或发送消息。下次连接需要重新扫码。"):
            return
        close(pause=True)
        try:
            store.revoke()
        except OSError:
            return messagebox.showerror("移除失败","共享已停止，但配对记录尚未删除，请检查写入权限。")
        saved = {}
        allow_chat.set(False)
        catalog = Catalog(Path.home()/".codex")
        export_button.configure(text="导入 ChatGPT 正文")
        idle()
        status.configure(text="已解除配对。请在自己的手机上重新扫码。")

    def toggle():
        nonlocal link
        if link:
            close(pause=True)
            return
        sources = {k for k,v in choices.items() if v.get()}
        if not sources:
            return messagebox.showinfo("选择来源","请至少选择一种记录。")
        chat = None
        if allow_chat.get():
            if "codex" not in sources:
                return messagebox.showinfo("选择来源","请同时勾选 Codex 对话。")
            if not saved.get("allow_chat") and not messagebox.askokcancel("允许手机长期续聊？",
                    "配对手机可向共享的 Codex 原会话发消息并使用电脑账号额度。"
                    "只读沙箱仍可能读取电脑文件或调用工具，额外授权请求会被拒绝。"
                    "下次打开工具会沿用此授权。暂停共享后可以取消勾选。"):
                return
            try:
                chat = TurnHub(find_codex())
            except ChatError as e:
                return messagebox.showerror("Codex 不可用",str(e))
        try:
            address = host.get().strip()
            if not valid_address(address):
                raise ValueError
            link = DesktopServer(address,catalog,sources,parse_port(port.get().strip()),chat=chat,store=store)
        except (ValueError,OSError):
            idle()
            status.configure(text="无法开启共享。请检查本机地址、端口和存储权限。")
            return
        threading.Thread(target=link.serve_forever,daemon=True).start()
        view.show("scan" if link.qr else "paired",code=link.qr,chat=bool(link.chat))
        tick(link)

    def tick(server):
        if server is not link:
            return
        if link.access:
            if view.mode != "paired":
                view.show("paired",chat=bool(link.chat))
            recent = link.last_seen and time.monotonic()-link.last_seen < 60
            activity = "最近 1 分钟有手机访问" if recent else "正在等待手机访问"
            status.configure(text=activity+"。\n下次打开工具将自动恢复共享。")
        else:
            seconds = int(link.ticket_until-time.monotonic())
            if seconds < 1:
                close()
                status.configure(text="二维码已过期，请重新开启配对。")
                return
            status.configure(text=link.problem or f"手机打开「桌面对话」→「扫码连接电脑」\n二维码剩余 {seconds//60}:{seconds%60:02d}，仅可使用一次")
        window.after(1000,lambda: tick(server))

    view.button.configure(command=toggle)
    view.revoke_button.configure(command=revoke)
    window.protocol("WM_DELETE_WINDOW",lambda:(close(),window.destroy()))
    idle()
    if saved and not saved.get("paused",False):
        window.after_idle(toggle)
    window.mainloop()


if __name__ == "__main__":
    import sys
    if "--self-test" in sys.argv:
        import tkinter as tk
        import zstandard
        from codex_chat import AppServer
        prepare_screen()
        window = tk.Tk()
        window.withdraw()
        server = DesktopServer("127.0.0.1",Catalog(Path.cwd()),set())
        view = DesktopView(window,["127.0.0.1"])
        view.show("ready")
        view.switches[2][0].invoke()
        assert view.allow_chat.get()
        view.show("scan",server.qr)
        assert all(button.instate(["disabled"]) for button,_ in view.switches)
        view.show("paired",chat=True)
        view.show("paused")
        assert all(not button.instate(["disabled"]) for button,_ in view.switches)
        window.update_idletasks()
        server.server_close()
        window.destroy()
    else:
        main()
