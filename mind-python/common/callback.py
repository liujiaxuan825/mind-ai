"""回调客户端：把 ParseResult 按契约 POST 回 Java file-service。"""

from __future__ import annotations

import asyncio
import logging

import httpx

from common.config import Settings
from common.contract import ParseResult

log = logging.getLogger("callback")


class CallbackClient:
    def __init__(self, settings: Settings):
        self._settings = settings

    async def send(self, callback_url: str, result: ParseResult) -> bool:
        """
        返回 True 表示 Java 已处理（包括「过期任务已忽略」这类业务性拒绝）。
        返回 False 表示网络/鉴权/服务端异常，调用方应决定是否重投任务。
        """
        payload = result.to_callback_json()
        headers = {
            "X-Parse-Token": self._settings.parse_token,
            "Content-Type": "application/json; charset=utf-8",
        }
        attempts = 3
        async with httpx.AsyncClient(timeout=self._settings.http_timeout_seconds) as client:
            for attempt in range(1, attempts + 1):
                try:
                    resp = await client.post(callback_url, json=payload, headers=headers)
                    body_text = resp.text[:500]

                    if resp.status_code == 401:
                        log.error("回调鉴权失败(401)，请检查 PARSE_TOKEN 与 Java mind.parse.callback-token 是否一致: %s", body_text)
                        return False

                    if resp.status_code in (200, 400):
                        # 200：已入库/已忽略；400：参数或正文不合法，Java 已自行标记失败。
                        # 两种情况都算「已送达」，不要重复投递。
                        try:
                            body = resp.json()
                        except Exception:
                            body = {}
                        log.info("回调完成 documentId=%s code=%s message=%s data=%s",
                                 result.document_id, body.get("code"), body.get("message"), body.get("data"))
                        return True

                    log.warning("回调非预期状态 %s（第 %d/%d 次）: %s",
                                resp.status_code, attempt, attempts, body_text)
                except Exception as exc:  # noqa: BLE001
                    log.warning("回调异常（第 %d/%d 次）: %s", attempt, attempts, exc)

                await asyncio.sleep(min(2 ** attempt, 5))

        log.error("回调最终失败 documentId=%s url=%s", result.document_id, callback_url)
        return False
