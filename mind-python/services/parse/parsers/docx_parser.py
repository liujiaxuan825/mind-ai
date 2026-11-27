"""Word(.docx) 解析：python-docx，输出接近 Markdown 的正文。"""

from __future__ import annotations

from services.parse.parsers.base import (
    CODE_EMPTY_CONTENT,
    ParsedDocument,
    ParseFailure,
    clean_text,
    estimate_pages,
)


def _docx_version() -> str:
    try:
        import docx

        return getattr(docx, "__version__", "unknown")
    except Exception:  # noqa: BLE001
        return "unknown"


def _heading_prefix(style_name: str) -> str | None:
    name = (style_name or "").strip().lower()
    if name.startswith("heading"):
        tail = "".join(ch for ch in name if ch.isdigit())
        level = int(tail) if tail else 1
        return "#" * min(max(level, 1), 6)
    if name in ("title",):
        return "#"
    if name in ("subtitle",):
        return "##"
    return None


def _list_prefix(style_name: str) -> str | None:
    name = (style_name or "").strip().lower()
    if "list bullet" in name or name.startswith("list paragraph"):
        return "- "
    if "list number" in name:
        return "1. "
    return None


def _table_to_markdown(table) -> str:
    rows: list[list[str]] = []
    for row in table.rows:
        cells = [clean_text(cell.text).replace("\n", " / ") for cell in row.cells]
        if any(cells):
            rows.append(cells)
    if not rows:
        return ""
    width = max(len(r) for r in rows)
    rows = [r + [""] * (width - len(r)) for r in rows]
    header = rows[0]
    separator = ["---"] * width
    body = rows[1:]
    lines = ["| " + " | ".join(header) + " |", "| " + " | ".join(separator) + " |"]
    lines.extend("| " + " | ".join(r) + " |" for r in body)
    return "\n".join(lines)


def parse_docx(path: str) -> ParsedDocument:
    from docx import Document

    try:
        doc = Document(path)
    except Exception as exc:  # noqa: BLE001
        raise ParseFailure("PARSE_ERROR", f"Word 文件打开失败: {exc}") from exc

    blocks: list[str] = []
    for paragraph in doc.paragraphs:
        text = paragraph.text.strip()
        if not text:
            continue
        style = paragraph.style.name if paragraph.style is not None else ""
        heading = _heading_prefix(style)
        bullet = _list_prefix(style)
        if heading:
            blocks.append(f"{heading} {text}")
        elif bullet:
            blocks.append(f"{bullet}{text}")
        else:
            blocks.append(text)

    for table in doc.tables:
        md = _table_to_markdown(table)
        if md:
            blocks.append(md)

    content = clean_text("\n\n".join(blocks))
    if not content:
        raise ParseFailure(CODE_EMPTY_CONTENT, "Word 文档没有可提取的文字（可能只有图片）")

    return ParsedDocument(
        content=content,
        page_count=estimate_pages(content),
        parser="python-docx",
        parser_version=_docx_version(),
        warnings=[],
    )
