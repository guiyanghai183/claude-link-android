"""Read only the desktop conversation index and visible messages.

No account tokens, settings, tool events or hidden reasoning are read into
the mobile protocol. No database path comes from the network.
"""
from __future__ import annotations

import contextlib
import datetime as dt
import io
import json
import re
import sqlite3
from collections import deque
from pathlib import Path

UUID = re.compile(r"[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}", re.I)
LIMIT = 2000


@contextlib.contextmanager
def database(path):
    if not path.is_file():
        raise FileNotFoundError
    uri = path.as_uri() + "?mode=ro"
    try:
        connection = sqlite3.connect(uri, uri=True, timeout=2)
        connection.execute("SELECT count(*) FROM sqlite_schema").fetchone()
    except sqlite3.OperationalError:
        # Some Windows projections are read-only snapshots without WAL files.
        if Path(str(path) + "-wal").exists():
            raise
        connection = sqlite3.connect(uri + "&immutable=1", uri=True)
    with contextlib.closing(connection):
        connection.execute("PRAGMA query_only=ON")
        connection.execute("PRAGMA trusted_schema=OFF")
        yield connection


def stamp(value):
    t = float(value or 0)
    if t > 10**11:
        t /= 1000
    return dt.datetime.fromtimestamp(t, dt.timezone.utc).isoformat().replace("+00:00", "Z")


def summary(kind, ident, title, updated):
    return {"kind": kind, "id": ident.lower(), "title": " ".join((title or "").split())[:140] or "未命名对话",
            "updatedAt": stamp(updated)}


class Catalog:
    def __init__(self, root):
        self.root = Path(root).resolve()
        self.accounts = {}
        self.export = {}

    def check_scope(self, kind, scopes):
        # Never merge different accounts in a shared installation or silently
        # switch a running pairing to a newly logged-in account.
        if len(scopes) > 1 or (scopes and self.accounts.setdefault(kind, scopes[0]) != scopes[0]):
            raise PermissionError("账号范围变化，请在桌面检查账号后重新配对")

    def cloud(self):
        with database(self.root / "sqlite" / "codex.db") as db:
            valid = """ FROM local_thread_catalog c JOIN local_thread_catalog_hosts h
                        ON c.host_id=h.host_id WHERE h.host_kind='chatgpt'
                        AND c.source_kind='chatgpt' AND c.missing_candidate=0"""
            hosts = db.execute("SELECT DISTINCT c.host_id" + valid).fetchall()
            self.check_scope("chatgpt", hosts)
            if not hosts:
                return []
            rows = db.execute("SELECT thread_id,display_title,source_updated_at" + valid +
                              " AND c.host_id=? ORDER BY source_updated_at DESC LIMIT ?", (hosts[0][0], LIMIT))
            return [summary("chatgpt", i, title, t) for i, title, t in rows if UUID.fullmatch(i or "")]

    def local(self):
        with database(self.root / "state_5.sqlite") as db:
            valid = """ FROM threads WHERE source='vscode' AND archived=0
                        AND originator='codex_work_desktop' AND creator_account_id IS NOT NULL
                        AND creator_user_id IS NOT NULL"""
            scopes = db.execute("SELECT DISTINCT creator_account_id,creator_user_id" + valid).fetchall()
            self.check_scope("codex", scopes)
            if not scopes:
                return {}
            rows = db.execute("""SELECT id, coalesce(nullif(name,''),title), updated_at, rollout_path""" + valid +
                              """ AND creator_account_id=? AND creator_user_id=?
                                  ORDER BY updated_at DESC LIMIT ?""", (*scopes[0], LIMIT))
            return {i.lower(): (summary("codex", i, title, t), path) for i, title, t, path in rows
                    if UUID.fullmatch(i or "")}

    def index(self, sources):
        result, notes = [], []
        for kind, label in (("chatgpt", "ChatGPT"), ("codex", "Codex")):
            if kind not in sources:
                continue
            try:
                rows = self.cloud() if kind == "chatgpt" else [r for r, _ in self.local().values()]
                if not rows:
                    notes.append(label + " 暂无可识别账号的本机记录")
                elif len(rows) == LIMIT:
                    notes.append(label + " 仅显示最近 2000 条")
                for row in rows:
                    row["readable"] = kind == "codex" or row["id"] in self.export
                result.extend(rows)
            except PermissionError:
                notes.append(label + " 检测到多个账号或账号变化，已暂停读取")
            except (OSError, sqlite3.Error, ValueError, TypeError):
                notes.append(label + " 本机索引暂时不可读")
        return {"threads": sorted(result, key=lambda x: x["updatedAt"], reverse=True), "notes": notes}

    def _items(self, ident):
        with database(self.root / "thread_history_1.sqlite") as db:
            rows = db.execute("""SELECT item_json FROM thread_items WHERE thread_id=?
                              AND item_type IN ('userMessage','agentMessage')
                              ORDER BY rollout_ordinal DESC LIMIT 3000""", (ident,))
            for (raw,) in rows:
                try:
                    item = json.loads(raw)
                except ValueError:
                    continue
                if item.get("type") == "userMessage":
                    text = "\n".join(b.get("text", "") for b in item.get("content", [])
                                     if b.get("type") == "text")
                    if text.strip():
                        yield "user", text
                elif (item.get("type") == "agentMessage" and item.get("phase") in (None, "final_answer")
                      and item.get("text")):
                    yield "assistant", item["text"]

    def _log(self, ident, filename):
        # Also support desktop builds storing completed turns as compressed JSONL.
        root = (self.root / "sessions").resolve()
        path = Path((filename or "").removeprefix("\\\\?\\")).resolve()
        if not path.exists():
            path = Path(str(path) + ".zst")
        path = path.resolve()
        if (not path.is_relative_to(root) or not path.is_file()
                or not path.name.endswith((ident + ".jsonl", ident + ".jsonl.zst"))):
            return
        with contextlib.ExitStack() as stack:
            f = stack.enter_context(path.open("rb"))
            if path.suffix == ".zst":
                import zstandard
                f = stack.enter_context(io.BufferedReader(zstandard.ZstdDecompressor().stream_reader(f)))
            seen = 0
            matched = False
            for line in f:
                seen += len(line)
                if seen > 256*1024*1024:
                    raise ValueError("文件过大")
                if len(line) > 2*1024*1024:
                    continue
                try:
                    row = json.loads(line)
                except (ValueError, UnicodeError):
                    continue
                item = row.get("payload") or {}
                if row.get("type") == "session_meta":
                    if item.get("id") != ident:
                        return
                    matched = True
                if matched and row.get("type") == "event_msg" and item.get("message"):
                    if item.get("type") == "user_message":
                        yield "user", item["message"]
                    elif item.get("type") == "agent_message" and item.get("phase") in (None, "final_answer"):
                        yield "assistant", item["message"]

    def messages(self, ident, offset=0, kind="codex"):
        local = self.local() if kind == "codex" else {}
        if not 0 <= offset < 3000 or (kind == "codex" and ident not in local):
            raise KeyError
        messages = []
        def page(rows):
            size = 0
            for n, (role, text) in enumerate(rows):
                if n < offset:
                    continue
                if size >= 160000 or len(messages) >= 40:
                    return offset + len(messages)
                text = text[:40000] + ("\n…（长消息已截断）" if len(text) > 40000 else "")
                messages.append({"role": role, "text": text})
                size += len(text)
            return None
        if kind == "chatgpt":
            if ident not in self.export or not any(r["id"] == ident for r in self.cloud()):
                raise KeyError
            more = page(self.export[ident])
            return {"messages": messages[::-1], "next": more}
        try:
            # An empty page at a nonzero offset can still belong to SQLite.
            # Only fall back when this thread has no visible indexed rows.
            import itertools
            rows = iter(self._items(ident))
            first = next(rows, None)
            if first is not None:
                more = page(itertools.chain((first,), rows))
                return {"messages": messages[::-1], "next": more if more and more < 3000 else None}
        except (OSError, sqlite3.Error):
            messages.clear()
            more = None
        if not messages:
            recent = deque(maxlen=3000)
            for role, body in self._log(ident, local[ident][1]):
                recent.append((role, body[:40001]))
            more = page(reversed(recent))
        return {"messages": messages[::-1], "next": more if more and more < 3000 else None}
