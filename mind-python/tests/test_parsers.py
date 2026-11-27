"""解析器离线冒烟测试：不依赖 MQ / Java，现场造 PDF / DOCX / MD 样例。

运行：python -m unittest discover -s tests -v
"""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from services.parse.parsers import extract_file
from services.parse.parsers.base import CODE_UNSUPPORTED_TYPE, ParseFailure


class ParserSmokeTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _make_pdf(self) -> Path:
        import pymupdf

        path = self.dir / "sample.pdf"
        doc = pymupdf.open()
        page = doc.new_page()
        page.insert_text((72, 72), "Mind AI PDF sample line one.", fontsize=12)
        page.insert_text((72, 96), "Second line for parsing verification.", fontsize=12)
        doc.new_page().insert_text((72, 72), "Page two content.", fontsize=12)
        doc.save(str(path))
        doc.close()
        return path

    def _make_docx(self) -> Path:
        from docx import Document

        path = self.dir / "sample.docx"
        doc = Document()
        doc.add_heading("项目说明", level=1)
        doc.add_paragraph("这是 Word 解析冒烟测试。")
        doc.add_paragraph("- 列表项一", style="List Bullet")
        table = doc.add_table(rows=2, cols=2)
        table.cell(0, 0).text = "字段"
        table.cell(0, 1).text = "含义"
        table.cell(1, 0).text = "taskId"
        table.cell(1, 1).text = "任务标识"
        doc.save(str(path))
        return path

    def _make_md(self) -> Path:
        path = self.dir / "sample.md"
        path.write_text("# 标题\n\n- 要点一\n- 要点二\n\n```java\nint a = 1;\n```\n", encoding="utf-8")
        return path

    def test_pdf(self) -> None:
        parsed = extract_file(str(self._make_pdf()), "pdf")
        self.assertIn("Mind AI PDF sample", parsed.content)
        self.assertEqual(parsed.page_count, 2)
        self.assertEqual(parsed.parser, "pymupdf")

    def test_docx(self) -> None:
        parsed = extract_file(str(self._make_docx()), "docx")
        self.assertIn("# 项目说明", parsed.content)
        self.assertIn("- 列表项一", parsed.content)
        self.assertIn("| 字段 | 含义 |", parsed.content)
        self.assertGreaterEqual(parsed.page_count, 1)

    def test_markdown(self) -> None:
        parsed = extract_file(str(self._make_md()), "md")
        self.assertIn("# 标题", parsed.content)
        self.assertIn("int a = 1;", parsed.content)

    def test_unsupported(self) -> None:
        path = self.dir / "legacy.doc"
        path.write_bytes(b"\xd0\xcf\x11\xe0")
        with self.assertRaises(ParseFailure) as ctx:
            extract_file(str(path), "doc")
        self.assertEqual(ctx.exception.code, CODE_UNSUPPORTED_TYPE)


if __name__ == "__main__":
    unittest.main()
