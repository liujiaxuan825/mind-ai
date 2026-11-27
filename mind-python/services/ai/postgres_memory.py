from __future__ import annotations

import logging
import time
from datetime import datetime
from typing import Any

from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool

log = logging.getLogger("ai.postgres_memory")


def _now_ms() -> int:
    return int(time.time() * 1000)


def _iso(value: Any) -> str:
    if isinstance(value, datetime):
        return value.isoformat(timespec="milliseconds")
    return str(value or "")


SCHEMA = [
    """
    CREATE TABLE IF NOT EXISTS mind_history_list (
        id BIGSERIAL PRIMARY KEY,
        windows_id VARCHAR(64) DEFAULT '',
        user_id BIGINT NOT NULL,
        content TEXT,
        create_time TIMESTAMP NOT NULL DEFAULT now(),
        create_time_timestamp BIGINT NOT NULL,
        update_time_timestamp BIGINT NOT NULL,
        is_deleted SMALLINT NOT NULL DEFAULT 0,
        is_named INTEGER,
        message_count INTEGER
    )
    """,
    """
    CREATE TABLE IF NOT EXISTS mind_chat_history (
        id BIGSERIAL PRIMARY KEY,
        memory_id VARCHAR(128) NOT NULL,
        message_type VARCHAR(16) NOT NULL,
        content TEXT NOT NULL,
        create_time_timestamp BIGINT NOT NULL DEFAULT 0,
        create_time TIMESTAMP NOT NULL DEFAULT now(),
        windows_id VARCHAR(64)
    )
    """,
    "CREATE INDEX IF NOT EXISTS idx_user_id ON mind_history_list USING btree (user_id)",
    "CREATE INDEX IF NOT EXISTS idx_history_windows_id ON mind_history_list USING btree (windows_id)",
    "CREATE INDEX IF NOT EXISTS idx_chat_history_memory_id ON mind_chat_history USING btree (memory_id)",
    "CREATE INDEX IF NOT EXISTS idx_chat_history_windows_id ON mind_chat_history USING btree (windows_id)",
]


class PostgresChatMemory:
    """把 ChatMemory 的接口落到 PostgreSQL 的 mind_history_list / mind_chat_history。"""

    def __init__(self, dsn: str, min_size: int = 1, max_size: int = 5) -> None:
        self._pool = ConnectionPool(
            dsn,
            min_size=min_size,
            max_size=max_size,
            kwargs={"autocommit": True, "row_factory": dict_row},
            open=False,
            timeout=5,
        )
        self._pool.open(wait=True, timeout=5)
        self._ensure_schema()

    def _ensure_schema(self) -> None:
        with self._pool.connection() as conn:
            for statement in SCHEMA:
                conn.execute(statement)

    def ensure_window(self, windows_id: str, user_id: int = 0, content: str = "新对话") -> None:
        windows_id = str(windows_id)
        with self._pool.connection() as conn:
            row = conn.execute(
                "SELECT id FROM mind_history_list WHERE windows_id = %s AND is_deleted = 0 LIMIT 1",
                (windows_id,),
            ).fetchone()
            if row:
                return
            now = _now_ms()
            conn.execute(
                """
                INSERT INTO mind_history_list
                    (windows_id, user_id, content, create_time_timestamp,
                     update_time_timestamp, is_deleted, is_named, message_count)
                VALUES (%s, %s, %s, %s, %s, 0, 0, 0)
                """,
                (windows_id, int(user_id or 0), content or "新对话", now, now),
            )

    def add_message(
        self,
        windows_id: str,
        message_type: str,
        content: str,
        user_id: int = 0,
    ) -> dict[str, Any]:
        windows_id = str(windows_id)
        message_type = (message_type or "USER").upper()
        self.ensure_window(windows_id, user_id)
        now = _now_ms()
        memory_id = f"{int(user_id or 0)}_{windows_id}"
        with self._pool.connection() as conn:
            row = conn.execute(
                """
                INSERT INTO mind_chat_history
                    (memory_id, message_type, content, create_time_timestamp,
                     create_time, windows_id)
                VALUES (%s, %s, %s, %s, now(), %s)
                RETURNING id, create_time
                """,
                (memory_id, message_type, content, now, windows_id),
            ).fetchone()
            conn.execute(
                """
                UPDATE mind_history_list
                SET update_time_timestamp = %s,
                    message_count = COALESCE(message_count, 0) + 1,
                    content = CASE
                        WHEN %s = 'USER' AND (content IS NULL OR content = '' OR content = '新对话')
                        THEN %s
                        ELSE content
                    END,
                    is_named = CASE WHEN %s = 'USER' THEN 1 ELSE is_named END
                WHERE windows_id = %s AND is_deleted = 0
                """,
                (now, message_type, content[:80], message_type, windows_id),
            )
        return {
            "id": int(row["id"]) if row else now,
            "memoryId": memory_id,
            "messageType": message_type,
            "content": content,
            "createTime": _iso(row.get("create_time")) if row else datetime.now().isoformat(timespec="milliseconds"),
            "createTimeTimestamp": now,
        }

    def history(self, windows_id: str) -> list[dict[str, Any]]:
        with self._pool.connection() as conn:
            rows = conn.execute(
                """
                SELECT id, memory_id, message_type, content, create_time, create_time_timestamp
                FROM mind_chat_history
                WHERE windows_id = %s
                ORDER BY create_time_timestamp ASC, id ASC
                """,
                (str(windows_id),),
            ).fetchall()
        return [
            {
                "id": int(row["id"]),
                "memoryId": row["memory_id"],
                "messageType": row["message_type"],
                "content": row["content"],
                "createTime": _iso(row["create_time"]),
                "createTimeTimestamp": int(row["create_time_timestamp"] or 0),
            }
            for row in rows
        ]

    def list_windows(self, user_id: int = 0) -> list[dict[str, Any]]:
        with self._pool.connection() as conn:
            if user_id:
                rows = conn.execute(
                    """
                    SELECT id, windows_id, user_id, content, create_time_timestamp, update_time_timestamp
                    FROM mind_history_list
                    WHERE is_deleted = 0 AND user_id = %s
                    ORDER BY update_time_timestamp DESC
                    """,
                    (int(user_id),),
                ).fetchall()
            else:
                rows = conn.execute(
                    """
                    SELECT id, windows_id, user_id, content, create_time_timestamp, update_time_timestamp
                    FROM mind_history_list
                    WHERE is_deleted = 0
                    ORDER BY update_time_timestamp DESC
                    """
                ).fetchall()
        return [
            {
                "id": int(row["id"]),
                "windowsId": row["windows_id"],
                "userId": int(row["user_id"] or 0),
                "content": row["content"] or "新对话",
                "createTimeTimestamp": int(row["create_time_timestamp"] or 0),
                "updateTimeTimestamp": int(row["update_time_timestamp"] or 0),
            }
            for row in rows
        ]

    def delete_window(self, windows_id: str) -> None:
        now = _now_ms()
        with self._pool.connection() as conn:
            conn.execute(
                """
                UPDATE mind_history_list
                SET is_deleted = 1, update_time_timestamp = %s
                WHERE windows_id = %s
                """,
                (now, str(windows_id)),
            )

    def summary(self, windows_id: str, max_chars: int = 900) -> str:
        messages = self.history(windows_id)
        if not messages:
            return ""
        parts = []
        for message in messages[-6:]:
            role = "用户" if message["messageType"].upper() == "USER" else "助手"
            parts.append(f"{role}：{message['content']}")
        return "\n".join(parts)[-max_chars:]

    def close(self) -> None:
        self._pool.close()
