from __future__ import annotations

import re
import unicodedata

# 近似 token 计数：中文单字 1 token，英文/数字按词计 1 token，标点 1 token。
# 生产环境可替换为模型 tokenizer；切片边界本身与计数器解耦。
_TOKEN_RE = re.compile(r"[\u4e00-\u9fff]|[A-Za-z0-9_]+|[^\s]")


def normalize(text: str) -> str:
    return unicodedata.normalize("NFKC", text or "").strip().lower()


def tokenize(text: str) -> list[str]:
    return _TOKEN_RE.findall(normalize(text))


def count_tokens(text: str) -> int:
    return len(tokenize(text))


def split_sentences(text: str) -> list[str]:
    """按中英文句末、换行切句，保留标点，避免把一句话从中间截断。"""
    text = (text or "").replace("\r\n", "\n").replace("\r", "\n")
    if not text.strip():
        return []
    parts = re.split(r"(?<=[。！？!?；;\n])", text)
    return [p.strip() for p in parts if p.strip()]


def truncate_tokens(text: str, max_tokens: int) -> str:
    """按 token 预算截断，尽量在标点处收尾。"""
    if max_tokens <= 0 or not text:
        return ""
    if count_tokens(text) <= max_tokens:
        return text
    tokens = tokenize(text)
    kept = tokens[:max_tokens]
    clipped = "".join(kept)
    # 中文 token 直接拼接；英文词之间补空格
    clipped = re.sub(r"(?<=[A-Za-z0-9_])(?=[A-Za-z0-9_])", " ", clipped)
    return clipped
