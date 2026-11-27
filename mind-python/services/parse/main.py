"""解析微服务入口。

一个进程同时提供：
- HTTP 健康检查（默认 :8090），便于 Docker/K8s 探活
- RabbitMQ 消费者（后台任务），消费 queue.doc.parse.py

启动：python -m services.parse.main
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
from contextlib import asynccontextmanager

import uvicorn
from fastapi import FastAPI

from common.config import get_settings
from common.logging_setup import setup_logging
from services.parse.worker import ParseWorker

log = logging.getLogger("main")


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    worker = ParseWorker(settings)
    app.state.worker = worker
    task = asyncio.create_task(worker.start(), name="parse-worker")

    def _on_done(t: asyncio.Task) -> None:
        if t.cancelled():
            return
        exc = t.exception()
        if exc:
            log.error("解析 worker 异常退出: %s", exc, exc_info=exc)

    task.add_done_callback(_on_done)
    log.info("解析服务启动，健康检查 :%d/health", settings.parse_health_port)
    try:
        yield
    finally:
        await worker.stop()
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task


app = FastAPI(title="Mind Parse Service", version="1.0.0", lifespan=lifespan)


@app.get("/health")
async def health() -> dict:
    worker: ParseWorker = app.state.worker
    return {
        "status": "ok" if worker.state.get("running") else "starting",
        "service": "mind-parse-service",
        "queue": worker.state.get("queue"),
        "processed": worker.state.get("processed", 0),
        "failed": worker.state.get("failed", 0),
        "lastTaskAt": worker.state.get("lastTaskAt"),
        "lastDocumentId": worker.state.get("lastDocumentId"),
        "lastError": worker.state.get("lastError"),
    }


if __name__ == "__main__":
    settings = get_settings()
    setup_logging()
    uvicorn.run(
        "services.parse.main:app",
        host=settings.bind_host,
        port=settings.parse_health_port,
        log_level=settings.log_level.lower(),
    )
