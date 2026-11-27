"""解析器公共底座：结果结构、错误码、文本清洗。"""

from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass, field
from typing import List, Optional

CODE_UNSUPPORTED_TYPE = "UNSUPPORTED_TYPE"
CODE_ENCRYPTED = "ENCRYPTED"
CODE_EMPTY_CONTENT = "EMPTY_CONTENT"
CODE_PARSE_ERROR = "PARSE_ERROR"
CODE_CONTENT_TOO_LARGE = "CONTENT_TOO_LARGE"
CODE_DOWNLOAD_FAILED = "DOWNLOAD_FAILED"
CODE_TIMEOUT = "TIMEOUT"


class ParseFailure(Exception):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


@dataclass
class ParsedDocument:
    content: str
    page_count: Optional[int]
    parser: str
    parser_version: str
    warnings: List[str] = field(default_factory=list)


_CJK_LINEBREAK = re.compile(r"(?<=[\u4e00-\u9fff])\n(?=[\u4e00-\u9fff])")
_MULTI_BLANK = re.compile(r"\n{3,}")


def clean_text(raw: str) -> str:
    """
    统一正文格式：
    - NFC 归一化，去掉 NUL / 控制字符（保留 \\n \\t）
    - 行尾空白清理、3 个以上空行压成 1 个空行
    - 中文段落内部的硬换行合并（PDF 常见），英文/代码缩进不受影响
    """
    if not raw:
        return ""
    text = raw.replace("\u0000", "").replace("\u00ad", "")
    text = unicodedata.normalize("NFC", text)
    text = text.replace("\r\n", "\n").replace("\r", "\n")

    chars = []
    for ch in text:
        if ch in "\n\t":
            chars.append(ch)
        elif unicodedata.category(ch)[0] == "C":
            continue
        else:
            chars.append(ch)
    text = "".join(chars)

    text = "\n".join(line.rstrip() for line in text.split("\n"))
    text = _CJK_LINEBREAK.sub("", text)
    text = _MULTI_BLANK.sub("\n\n", text)
    return text.strip()


def replacement_ratio(text: str) -> float:
    """乱码/替换字符占比，用来判断该不该换解析器。"""
    if not text:
        return 0.0
    bad = sum(1 for ch in text if ch == "\ufffd")
    return bad / len(text)


def estimate_pages(content: str) -> int:
    # 与 Java 侧一致的兜底口径：2000 字/页
    return max(1, -(-len(content) // 2000))
