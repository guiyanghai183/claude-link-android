"""Optional, user-selected ChatGPT export. Never read unrelated ZIP entries."""
import json
import re
import zipfile
from pathlib import Path

MAX_BYTES = 256 * 1024 * 1024


def active_text(row):
    mapping = row.get("mapping", {})
    cursor = row.get("current_node")
    seen = set()
    result = []
    while cursor and cursor in mapping and cursor not in seen:
        seen.add(cursor)
        node = mapping[cursor]
        cursor = node.get("parent")
        msg = node.get("message") or {}
        role = (msg.get("author") or {}).get("role")
        if role not in ("user", "assistant") or msg.get("recipient", "all") != "all":
            continue
        if (msg.get("metadata") or {}).get("is_visually_hidden_from_conversation"):
            continue
        if msg.get("channel") not in (None, "final"):
            continue
        content = msg.get("content") or {}
        if content.get("content_type") not in ("text", "multimodal_text"):
            continue
        body = "\n".join(part for part in content.get("parts", []) if isinstance(part, str)).strip()
        if body:
            result.append((role, body[:40001]))
        if len(result) >= 3000:
            break
    return result


def load_export(path, allowed):
    result = {}
    def parse(raw):
        items = json.loads(raw)
        if not isinstance(items, list):
            raise ValueError("需要 conversation 列表")
        for item in items:
            ident = str(item.get("conversation_id") or item.get("id") or "").lower()
            if ident in allowed:
                visible = active_text(item)
                if visible:
                    result[ident] = visible
    path = Path(path)
    if path.suffix.lower() == ".zip":
        total = 0
        with zipfile.ZipFile(path) as archive:
            for entry in archive.infolist():
                if not re.fullmatch(r"conversations(?:[-_]\d+)?\.json", Path(entry.filename).name):
                    continue
                total += entry.file_size
                if total > MAX_BYTES:
                    raise ValueError("记录过大，请单独选择一个 JSON 分卷")
                parse(archive.read(entry))
    else:
        if path.stat().st_size > MAX_BYTES:
            raise ValueError("文件过大")
        parse(path.read_bytes())
    if not result:
        raise ValueError("没有匹配当前账号目录的正文")
    return result
