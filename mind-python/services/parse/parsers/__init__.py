"""按扩展名选择解析器。

当前覆盖：PDF、Word(.docx)、Markdown(.md/.markdown)、纯文本(.txt)。
旧版 .doc 不支持（二进制格式，主流 Python 解析器都需要 LibreOffice 转换），直接返回明确错误码。
"""

from __future__ import annotations

from services.parse.parsers.base import CODE_UNSUPPORTED_TYPE, ParsedDocument, ParseFailure
from services.parse.parsers.docx_parser import parse_docx
from services.parse.parsers.markdown_parser import parse_markdown
from services.parse.parsers.pdf_parser import parse_pdf

PDF_SUFFIXES = {"pdf"}
WORD_SUFFIXES = {"docx"}
MARKDOWN_SUFFIXES = {"md", "markdown", "mdown"}
TEXT_SUFFIXES = {"txt", "log", "csv", "json"}

SUPPORTED_SUFFIXES = PDF_SUFFIXES | WORD_SUFFIXES | MARKDOWN_SUFFIXES | TEXT_SUFFIXES


def extract_file(path: str, suffix: str, mime_type: str | None = None, enable_ocr: bool = False) -> ParsedDocument:
    ext = (suffix or "").lower().lstrip(".")

    if ext in PDF_SUFFIXES or (not ext and (mime_type or "").startswith("application/pdf")):
        return parse_pdf(path, enable_ocr=enable_ocr)
    if ext in WORD_SUFFIXES:
        return parse_docx(path)
    if ext in MARKDOWN_SUFFIXES:
        return parse_markdown(path, parser_name="markdown")
    if ext in TEXT_SUFFIXES:
        return parse_markdown(path, parser_name="text")
    if ext == "doc":
        raise ParseFailure(
            CODE_UNSUPPORTED_TYPE,
            "暂不支持旧版 .doc，请另存为 .docx 后重新上传",
        )

    raise ParseFailure(
        CODE_UNSUPPORTED_TYPE,
        f"暂不支持的文件类型: {ext or mime_type or 'unknown'}（当前支持 pdf / docx / md / txt）",
    )
