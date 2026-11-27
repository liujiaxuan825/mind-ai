from __future__ import annotations

import threading
import time
from datetime import datetime
from typing import Any


def _now_ms() -> int:
    return int(time.time() * 1000)


def _iso_now() -> str:
    return datetime.now().astimezone().isoformat(timespec="milliseconds")


class ChatMemory:
    """进程内会话记忆。

    先让 Chat 页面和 Agent 流式链路跑通；生产环境再把这一层替换成
    mind_history_list / mind_chat_history 两张表的持久化实现。
    """

    def __init__(self) -> None:
        self._windows: dict[str, dict[str, Any]] = {}
        self._messages: dict[str, list[dict[str, Any]]] = {}
        self._lock = threading.Lock()

    def ensure_window(self, windows_id: str, user_id: int = 0, content: str = "新对话") -> None:
        windows_id = str(windows_id)
        with self._lock:
            if windows_id in self._windows:
                return
            now = _now_ms()
            self._windows[windows_id] = {
                "id": now,
                "windowsId": windows_id,
                "userId": user_id,
                "content": content,
                "createTimeTimestamp": now,
                "updateTimeTimestamp": now,
            }
            self._messages[windows_id] = []

    def add_message(self, windows_id: str, message_type: str, content: str, user_id: int = 0) -> dict[str, Any]:
        windows_id = str(windows_id)
        self.ensure_window(windows_id, user_id)
        now = _now_ms()
        message = {
            "id": now,
            "memoryId": f"{windows_id}-{now}",
            "messageType": message_type,
            "content": content,
            "createTime": _iso_now(),
            "createTimeTimestamp": now,
        }
        with self._lock:
            self._messages[windows_id].append(message)
            window = self._windows[windows_id]
            window["updateTimeTimestamp"] = now
            if message_type.upper() == "USER" and window["content"] in ("", "新对话"):
                window["content"] = content[:80]
        return message

    def history(self, windows_id: str) -> list[dict[str, Any]]:
        with self._lock:
            return list(self._messages.get(str(windows_id), []))

    def list_windows(self, user_id: int = 0) -> list[dict[str, Any]]:
        with self._lock:
            windows = list(self._windows.values())
            if user_id:
                windows = [w for w in windows if int(w.get("userId") or 0) == int(user_id)]
            return sorted(windows, key=lambda w: int(w.get("updateTimeTimestamp") or 0), reverse=True)

    def delete_window(self, windows_id: str) -> None:
        with self._lock:
            self._windows.pop(str(windows_id), None)
            self._messages.pop(str(windows_id), None)

    def summary(self, windows_id: str, max_chars: int = 900) -> str:
        messages = self.history(windows_id)
        if not messages:
            return ""
        parts = []
        for message in messages[-6:]:
            role = "用户" if message["messageType"].upper() == "USER" else "助手"
            parts.append(f"{role}：{message['content']}")
        text = "\n".join(parts)
        return text[-max_chars:]
