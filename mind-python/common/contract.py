"""Java <-> Python 解析契约的 Pydantic 模型。

字段名严格对齐 docs/文档解析-Python微服务接口约定.md：
- 入参 ParseTaskDTO：camelCase，ID 全字符串，fileSize 兼容字符串/数字
- 出参 ParseResultDTO：camelCase，成功时 contentText 必填，失败时 errorCode/errorMsg 必填

Java 侧会忽略多余字段，这里也设置 extra="ignore"，以后加字段不会互相打挂。
"""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
from typing import Any, List, Optional

from pydantic import BaseModel, ConfigDict, Field, field_validator

# Windows 上 zoneinfo 需要额外 tzdata 包，这里直接用固定 +08:00，避免多一个运行依赖
CST = timezone(timedelta(hours=8))


def now_iso() -> str:
    """ISO-8601 带时区，和 Java 的 OffsetDateTime 对齐。"""
    return datetime.now(CST).isoformat(timespec="seconds")


class ParseTask(BaseModel):
    model_config = ConfigDict(extra="ignore", populate_by_name=True)

    task_id: str = Field(alias="taskId")
    document_id: str = Field(alias="documentId")
    knowledge_id: Optional[str] = Field(default=None, alias="knowledgeId")
    user_id: Optional[str] = Field(default=None, alias="userId")

    file_name: Optional[str] = Field(default=None, alias="fileName")
    file_key: Optional[str] = Field(default=None, alias="fileKey")
    file_size: Optional[str] = Field(default=None, alias="fileSize")
    mime_type: Optional[str] = Field(default=None, alias="mimeType")
    file_extension: Optional[str] = Field(default=None, alias="fileExtension")

    download_url: str = Field(alias="downloadUrl")
    callback_url: str = Field(alias="callbackUrl")

    submitted_at: Optional[str] = Field(default=None, alias="submittedAt")
    attempt: Optional[int] = Field(default=None, alias="attempt")
    parser_hint: Optional[str] = Field(default=None, alias="parserHint")

    @field_validator("file_size", mode="before")
    @classmethod
    def _coerce_size(cls, value: Any) -> Optional[str]:
        # Java 把 Long 全局序列化成字符串，这里统一成字符串，解析时再 int()
        if value is None:
            return None
        return str(value)

    @field_validator("attempt", mode="before")
    @classmethod
    def _coerce_attempt(cls, value: Any) -> Optional[int]:
        if value is None or value == "":
            return None
        return int(value)

    @property
    def suffix(self) -> str:
        """小写扩展名（不含点），优先用契约字段，其次从文件名兜底。"""
        ext = (self.file_extension or "").strip().lstrip(".").lower()
        if ext:
            return ext
        name = self.file_name or ""
        if "." in name:
            return name.rsplit(".", 1)[-1].lower()
        return ""


class ParseResult(BaseModel):
    model_config = ConfigDict(extra="ignore", populate_by_name=True)

    task_id: str = Field(alias="taskId")
    document_id: str = Field(alias="documentId")
    success: bool

    content_text: Optional[str] = Field(default=None, alias="contentText")
    char_count: Optional[int] = Field(default=None, alias="charCount")
    page_count: Optional[int] = Field(default=None, alias="pageCount")

    parser: Optional[str] = None
    parser_version: Optional[str] = Field(default=None, alias="parserVersion")
    duration_ms: Optional[int] = Field(default=None, alias="durationMs")
    warnings: Optional[List[str]] = None

    error_code: Optional[str] = Field(default=None, alias="errorCode")
    error_msg: Optional[str] = Field(default=None, alias="errorMsg")
    parsed_at: Optional[str] = Field(default=None, alias="parsedAt")

    def to_callback_json(self) -> dict:
        # 只发契约里有的字段，空值保留成 null，Java 侧能明确看出「没有这个值」
        return self.model_dump(by_alias=True, exclude_none=False)
