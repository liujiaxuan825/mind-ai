"""单个解析任务的处理：下载原文件 -> 选择解析器 -> 返回正文。"""

from __future__ import annotations

import asyncio
import logging
import os
import tempfile
from pathlib import Path

import httpx

from common.config import Settings
from common.contract import ParseTask
from services.parse.parsers import extract_file
from services.parse.parsers.base import (
    CODE_DOWNLOAD_FAILED,
    CODE_TIMEOUT,
    CODE_UNSUPPORTED_TYPE,
    ParsedDocument,
    ParseFailure,
)

log = logging.getLogger("processor")


async def _download(task: ParseTask, settings: Settings) -> Path:
    suffix = task.suffix or "bin"
    fd, tmp_path = tempfile.mkstemp(prefix="mind_parse_", suffix=f".{suffix}")
    os.close(fd)

    headers = {"X-Parse-Token": settings.parse_token}
    try:
        async with httpx.AsyncClient(timeout=settings.http_timeout_seconds, follow_redirects=True) as client:
            async with client.stream("GET", task.download_url, headers=headers) as resp:
                if resp.status_code == 401:
                    raise ParseFailure("DOWNLOAD_FAILED", "内部下载接口鉴权失败(401)，请检查 PARSE_TOKEN")
                if resp.status_code == 404:
                    raise ParseFailure("FILE_NOT_FOUND", "原文件不存在（Java 返回 404）")
                if resp.status_code >= 400:
                    raise ParseFailure(CODE_DOWNLOAD_FAILED, f"下载原文件失败: HTTP {resp.status_code}")

                declared = resp.headers.get("content-length")
                if declared and int(declared) > settings.max_file_bytes:
                    raise ParseFailure(CODE_DOWNLOAD_FAILED, f"文件超过 {settings.max_file_bytes // 1024 // 1024}MB 上限")

                written = 0
                with open(tmp_path, "wb") as fh:
                    async for chunk in resp.aiter_bytes():
                        written += len(chunk)
                        if written > settings.max_file_bytes:
                            raise ParseFailure(CODE_DOWNLOAD_FAILED, "文件超过体积上限，已中止下载")
                        fh.write(chunk)
        if written == 0:
            raise ParseFailure(CODE_DOWNLOAD_FAILED, "下载到的文件为空")
        log.info("下载完成 documentId=%s bytes=%d", task.document_id, written)
        return Path(tmp_path)
    except httpx.TimeoutException as exc:
        _safe_remove(tmp_path)
        raise ParseFailure(CODE_TIMEOUT, f"下载原文件超时: {exc}") from exc
    except httpx.HTTPError as exc:
        _safe_remove(tmp_path)
        raise ParseFailure(CODE_DOWNLOAD_FAILED, f"下载原文件异常: {exc}") from exc
    except ParseFailure:
        _safe_remove(tmp_path)
        raise
    except Exception as exc:  # noqa: BLE001
        _safe_remove(tmp_path)
        raise ParseFailure(CODE_DOWNLOAD_FAILED, f"下载原文件异常: {exc}") from exc


def _safe_remove(path: str) -> None:
    try:
        os.remove(path)
    except OSError:
        pass


async def process_task(task: ParseTask, settings: Settings) -> ParsedDocument:
    suffix = task.suffix
    if suffix == "doc":
        raise ParseFailure(CODE_UNSUPPORTED_TYPE, "暂不支持旧版 .doc，请另存为 .docx 后重新上传")

    path = await _download(task, settings)
    try:
        log.info("开始解析 documentId=%s file=%s suffix=%s", task.document_id, task.file_name, suffix or "?")
        # 解析是 CPU/IO 密集同步逻辑，放到线程池，避免阻塞 MQ 心跳
        parsed = await asyncio.to_thread(
            extract_file, str(path), suffix, task.mime_type, settings.enable_ocr
        )
        return parsed
    finally:
        _safe_remove(str(path))
