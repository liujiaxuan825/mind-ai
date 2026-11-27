from __future__ import annotations

import asyncio
import json
import logging
from typing import Any

import aio_pika
from aio_pika.abc import AbstractIncomingMessage

from common.config import Settings
from .runtime import AgentRuntime

log = logging.getLogger("ai.indexer")


class DocumentIndexWorker:
    """消费 Java 侧 queue.doc.milvus，把解析完成的正文切成父子片。

    Java 的 DocumentMqMsgDTO 已经带 contentText，因此不需要再回查 HTTP 或 OSS。
    单条消息失败只记录，不无限 requeue；索引可以后续通过 /api/ai/index 重建。
    """

    def __init__(self, runtime: AgentRuntime, settings: Settings) -> None:
        self.runtime = runtime
        self.settings = settings
        self._connection = None
        self._stopping = asyncio.Event()
        self.state: dict[str, Any] = {
            "running": False,
            "queue": "queue.doc.milvus",
            "processed": 0,
            "failed": 0,
            "lastDocumentId": None,
            "lastError": None,
        }

    async def start(self) -> None:
        self._connection = await aio_pika.connect_robust(self.settings.rabbitmq_url)
        channel = await self._connection.channel()
        await channel.set_qos(prefetch_count=1)
        queue = await channel.declare_queue(self.state["queue"], passive=True)
        self.state["running"] = True
        log.info("文档索引消费者已启动：queue=%s", self.state["queue"])
        try:
            async with queue.iterator() as iterator:
                async for message in iterator:
                    if self._stopping.is_set():
                        break
                    await self._handle(message)
        finally:
            self.state["running"] = False
            if self._connection and not self._connection.is_closed:
                await self._connection.close()

    async def stop(self) -> None:
        self._stopping.set()
        if self._connection and not self._connection.is_closed:
            await self._connection.close()

    async def _handle(self, message: AbstractIncomingMessage) -> None:
        async with message.process(requeue=False):
            try:
                payload = json.loads(message.body.decode("utf-8"))
                doc_id = payload.get("id")
                content = payload.get("contentText") or ""
                self.state["lastDocumentId"] = doc_id
                if not doc_id or not content.strip():
                    log.warning("跳过空正文索引消息 documentId=%s", doc_id)
                    return
                if int(payload.get("isDeleted") or 0) == 1:
                    log.info("跳过已删除文档 documentId=%s", doc_id)
                    return

                bundle = await asyncio.to_thread(
                    self.runtime.index,
                    str(doc_id),
                    str(payload.get("name") or ""),
                    content,
                    str(payload.get("knowledgeId") or ""),
                )
                self.state["processed"] += 1
                log.info(
                    "文档索引完成 documentId=%s parents=%d children=%d",
                    doc_id, bundle.parent_count, bundle.child_count,
                )
            except Exception as exc:
                self.state["failed"] += 1
                self.state["lastError"] = str(exc)
                log.exception("文档索引失败")
