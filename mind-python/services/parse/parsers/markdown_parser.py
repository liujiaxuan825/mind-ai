"""Markdown / 纯文本解析：按 UTF-8 读取，保留原有结构。

Markdown 本身就是契约认可的正文格式，不做渲染转换，避免丢标题层级与列表。
"""

from __future__ import annotations

from pathlib import Path

from charset_normalizer import from_bytes

from services.parse.parsers.base import (
    CODE_EMPTY_CONTENT,
    ParsedDocument,
    ParseFailure,
    clean_text,
    estimate_pages,
)


def _read_text(path: str) -> str:
    data = Path(path).read_bytes()
    try:
        return data.decode("utf-8-sig")
    except UnicodeDecodeError:
        best = from_bytes(data).best()
        if best is None:
            raise ParseFailure("PARSE_ERROR", "文件编码无法识别（既不是 UTF-8，也无法自动检测）")
        return str(best)


def parse_markdown(path: str, parser_name: str = "markdown") -> ParsedDocument:
    text = _read_text(path)
    content = clean_text(text)
    if not content:
        raise ParseFailure(CODE_EMPTY_CONTENT, "文件内容为空")

    return ParsedDocument(
        content=content,
        page_count=estimate_pages(content),
        parser=parser_name,
        parser_version="stdlib",
        warnings=[],
    )
