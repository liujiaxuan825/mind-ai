"""RabbitMQ 消费端：queue.doc.parse.py -> 解析 -> 回调 Java。"""

from __future__ import annotations

import asyncio
import logging
import time
from typing import Any

import aio_pika
from aio_pika import DeliveryMode, Message
from aio_pika.abc import AbstractIncomingMessage, AbstractQueue

from common.callback import CallbackClient
from common.config import Settings
from common.contract import ParseResult, ParseTask, now_iso
from services.parse.processor import process_task
from services.parse.parsers.base import (
    CODE_CONTENT_TOO_LARGE,
    CODE_PARSE_ERROR,
    CODE_TIMEOUT,
    ParseFailure,
    estimate_pages,
)

log = logging.getLogger("worker")

RETRY_HEADER = "x-parse-attempt"


class ParseWorker:
    def __init__(self, settings: Settings):
        self._settings = settings
        self._callback = CallbackClient(settings)
        self._connection: aio_pika.abc.AbstractRobustConnection | None = None
        self._queue: AbstractQueue | None = None
        self._stopping = asyncio.Event()

        # 供 /health 展示
        self.state: dict[str, Any] = {
            "running": False,
            "queue": settings.parse_queue,
            "lastTaskAt": None,
            "lastDocumentId": None,
            "lastError": None,
            "processed": 0,
            "failed": 0,
        }

    async def start(self) -> None:
        self._connection = await aio_pika.connect_robust(self._settings.rabbitmq_url)
        channel = await self._connection.channel()
        await channel.set_qos(prefetch_count=self._settings.parse_prefetch)

        # 队列由 Java 侧声明（带死信参数），这里只做 passive 检查，自己 declare 会因参数不一致报错
        self._queue = await channel.declare_queue(self._settings.parse_queue, passive=True)
        self.state["running"] = True
        log.info("解析服务已启动：queue=%s prefetch=%d token=%s ocr=%s",
                 self._settings.parse_queue, self._settings.parse_prefetch,
                 "configured" if self._settings.parse_token else "missing",
                 self._settings.enable_ocr)

        try:
            async with self._queue.iterator() as iterator:
                async for message in iterator:
                    if self._stopping.is_set():
                        break
                    await self._handle(channel, message)
        finally:
            self.state["running"] = False
            if self._connection and not self._connection.is_closed:
                await self._connection.close()

    async def stop(self) -> None:
        self._stopping.set()
        if self._connection and not self._connection.is_closed:
            await self._connection.close()

    async def _handle(self, channel: aio_pika.abc.AbstractChannel, message: AbstractIncomingMessage) -> None:
        # 正常退出=ack；处理逻辑内部负责把失败路径也走完，绝不让异常冒泡触发无限 requeue
        async with message.process(requeue=False):
            task: ParseTask | None = None
            started = time.monotonic()
            try:
                task = ParseTask.model_validate_json(message.body)
                self.state["lastTaskAt"] = now_iso()
                self.state["lastDocumentId"] = task.document_id
                attempt = int((message.headers or {}).get(RETRY_HEADER, 1))
                log.info("收到解析任务 documentId=%s taskId=%s file=%s attempt=%d",
                         task.document_id, task.task_id, task.file_name, attempt)

                parsed = await asyncio.wait_for(
                    process_task(task, self._settings),
                    timeout=self._settings.parse_task_timeout_seconds,
                )
                if len(parsed.content) > self._settings.max_content_chars:
                    raise ParseFailure(
                        CODE_CONTENT_TOO_LARGE,
                        f"正文 {len(parsed.content)} 字符，超过 {self._settings.max_content_chars} 上限",
                    )

                duration_ms = int((time.monotonic() - started) * 1000)
                result = ParseResult(
                    taskId=task.task_id,
                    documentId=task.document_id,
                    success=True,
                    contentText=parsed.content,
                    charCount=len(parsed.content),
                    pageCount=parsed.page_count or estimate_pages(parsed.content),
                    parser=parsed.parser,
                    parserVersion=parsed.parser_version,
                    durationMs=duration_ms,
                    warnings=parsed.warnings or None,
                    parsedAt=now_iso(),
                )
                delivered = await self._callback.send(task.callback_url, result)
                self.state["processed"] += 1
                log.info("解析成功 documentId=%s parser=%s chars=%d pages=%s 耗时=%dms warnings=%s",
                         task.document_id, parsed.parser, len(parsed.content),
                         parsed.page_count, duration_ms, parsed.warnings or "-")
                if not delivered:
                    self.state["lastError"] = "callback failed"
                    await self._requeue_or_give_up(channel, message, task, attempt, "回调失败")

            except ParseFailure as failure:
                self.state["failed"] += 1
                self.state["lastError"] = f"{failure.code}: {failure.message}"
                log.warning("解析失败 documentId=%s code=%s message=%s",
                            task.document_id if task else "?", failure.code, failure.message)
                if task is not None:
                    await self._send_failure(task, failure.code, failure.message, started)
            except asyncio.TimeoutError:
                self.state["failed"] += 1
                timeout_seconds = int(self._settings.parse_task_timeout_seconds)
                self.state["lastError"] = f"{CODE_TIMEOUT}: 解析时间过长（超过 {timeout_seconds} 秒）"
                log.warning("解析超时 documentId=%s 超过 %ss", task.document_id if task else "?", timeout_seconds)
                if task is not None:
                    await self._send_failure(
                        task,
                        CODE_TIMEOUT,
                        f"解析时间过长（超过 {timeout_seconds} 秒），请重试",
                        started,
                    )
            except Exception as exc:  # noqa: BLE001
                self.state["lastError"] = f"PARSE_ERROR: {exc}"
                log.exception("解析任务异常 documentId=%s", task.document_id if task else "?")
                if task is None:
                    return
                attempt = int((message.headers or {}).get(RETRY_HEADER, 1))
                if attempt < self._settings.parse_max_retry:
                    await self._republish(channel, message, attempt + 1)
                else:
                    self.state["failed"] += 1
                    await self._send_failure(task, CODE_PARSE_ERROR, str(exc), started)

    async def _send_failure(self, task: ParseTask, code: str, message: str, started: float) -> None:
        result = ParseResult(
            taskId=task.task_id,
            documentId=task.document_id,
            success=False,
            errorCode=code,
            errorMsg=message,
            durationMs=int((time.monotonic() - started) * 1000),
            parsedAt=now_iso(),
        )
        delivered = await self._callback.send(task.callback_url, result)
        if not delivered:
            self.state["lastError"] = "failure callback failed"

    async def _requeue_or_give_up(self, channel, message, task: ParseTask, attempt: int, reason: str) -> None:
        if attempt < self._settings.parse_max_retry:
            log.warning("回调未送达，重投任务 documentId=%s attempt=%d", task.document_id, attempt + 1)
            await self._republish(channel, message, attempt + 1)
        else:
            log.error("回调多次失败且已达重试上限 documentId=%s reason=%s", task.document_id, reason)

    async def _republish(self, channel, message: AbstractIncomingMessage, next_attempt: int) -> None:
        headers = dict(message.headers or {})
        headers[RETRY_HEADER] = next_attempt
        await channel.default_exchange.publish(
            Message(
                body=message.body,
                headers=headers,
                content_type="application/json",
                delivery_mode=DeliveryMode.PERSISTENT,
                message_id=(message.message_id or ""),
            ),
            routing_key=self._settings.parse_queue,
        )
