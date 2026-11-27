"""PDF 解析：PyMuPDF 为主，pdfplumber 兜底，扫描件可选 OCR。"""

from __future__ import annotations

import logging
import os
import tempfile

try:  # 新版 PyMuPDF 推荐模块名 pymupdf，老版本只有 fitz
    import pymupdf as mupdf
except ImportError:  # pragma: no cover
    import fitz as mupdf  # type: ignore[no-redef]

from services.parse.parsers.base import (
    CODE_EMPTY_CONTENT,
    CODE_ENCRYPTED,
    CODE_CONTENT_TOO_LARGE,
    ParsedDocument,
    ParseFailure,
    clean_text,
    replacement_ratio,
)

log = logging.getLogger("parser.pdf")


def _pymupdf_version() -> str:
    try:
        return getattr(mupdf, "VersionBind", None) or ".".join(str(x) for x in mupdf.version[:3])
    except Exception:  # noqa: BLE001
        return "unknown"


def _extract_with_pymupdf(path: str) -> tuple[str, int]:
    doc = mupdf.open(path)
    try:
        if doc.needs_pass:
            raise ParseFailure(CODE_ENCRYPTED, "PDF 已加密，无法解析")
        pages = []
        for page in doc:
            pages.append(page.get_text("text", sort=True))
        return clean_text("\n\n".join(pages)), doc.page_count
    finally:
        doc.close()


def _extract_with_pdfplumber(path: str) -> tuple[str, int]:
    import pdfplumber

    with pdfplumber.open(path) as pdf:
        pages = []
        for page in pdf.pages:
            pages.append(page.extract_text() or "")
        return clean_text("\n\n".join(pages)), len(pdf.pages)


def _ocr_pdf(path: str) -> tuple[str, int]:
    """扫描件 OCR：按页渲染 200dpi 再识别，依赖 requirements-ocr.txt（默认不装）。"""
    from rapidocr_onnxruntime import RapidOCR  # type: ignore

    engine = RapidOCR()
    doc = mupdf.open(path)
    lines = []
    try:
        for page in doc:
            pix = page.get_pixmap(dpi=200)
            fd, img_path = tempfile.mkstemp(suffix=".png")
            os.close(fd)
            try:
                pix.save(img_path)
                result, _ = engine(img_path)
                if result:
                    lines.extend(str(item[1]) for item in result)
            finally:
                try:
                    os.remove(img_path)
                except OSError:
                    pass
    finally:
        doc.close()
    return clean_text("\n".join(lines)), doc.page_count


def parse_pdf(path: str, enable_ocr: bool = False) -> ParsedDocument:
    warnings: list[str] = []
    try:
        content, pages = _extract_with_pymupdf(path)
        parser = "pymupdf"
        version = _pymupdf_version()
    except ParseFailure:
        raise
    except Exception as exc:  # noqa: BLE001
        log.warning("PyMuPDF 解析失败，尝试 pdfplumber: %s", exc)
        warnings.append(f"PyMuPDF 解析失败已回退: {exc}")
        content, pages = ("", 0)
        parser, version = "pymupdf", _pymupdf_version()

    ratio = replacement_ratio(content)
    chars_per_page = len(content) / max(pages, 1)

    # PyMuPDF 正常但编码坏了（替换字符多），或几乎没文本（扫描件）→ 用 pdfplumber 再试一次
    if ratio > 0.03 or chars_per_page < 30:
        try:
            alt_content, alt_pages = _extract_with_pdfplumber(path)
            if len(alt_content) > len(content) * 1.1 and replacement_ratio(alt_content) <= ratio:
                warnings.append("PyMuPDF 文本疑似乱码/缺失，已改用 pdfplumber 结果")
                content, pages = alt_content, alt_pages
                parser, version = "pdfplumber", _pdfplumber_version()
        except Exception as exc:  # noqa: BLE001
            warnings.append(f"pdfplumber 兜底失败: {exc}")

    if len(clean_text(content)) < 10 and enable_ocr:
        try:
            ocr_content, ocr_pages = _ocr_pdf(path)
            if ocr_content:
                warnings.append("PDF 无文本层，已使用 OCR 结果")
                content, pages = ocr_content, ocr_pages
                parser, version = "rapidocr", _rapidocr_version()
        except Exception as exc:  # noqa: BLE001
            warnings.append(f"OCR 失败: {exc}")

    content = clean_text(content)
    if not content:
        raise ParseFailure(
            CODE_EMPTY_CONTENT,
            "PDF 没有可提取的文本层（可能是扫描件）；如需识别请安装 requirements-ocr.txt 并设置 PARSE_ENABLE_OCR=true",
        )
    if len(content) > 8_000_000:
        raise ParseFailure(CODE_CONTENT_TOO_LARGE, "PDF 提取正文超过 8,000,000 字符")

    if replacement_ratio(content) > 0.02:
        warnings.append("正文仍存在替换字符，可能受 PDF 内嵌字体编码限制")

    return ParsedDocument(
        content=content,
        page_count=pages or None,
        parser=parser,
        parser_version=version,
        warnings=warnings,
    )


def _pdfplumber_version() -> str:
    try:
        import pdfplumber

        return getattr(pdfplumber, "__version__", "unknown")
    except Exception:  # noqa: BLE001
        return "unknown"


def _rapidocr_version() -> str:
    try:
        import rapidocr_onnxruntime

        return getattr(rapidocr_onnxruntime, "__version__", "unknown")
    except Exception:  # noqa: BLE001
        return "unknown"
