from __future__ import annotations

import hashlib
import math

import httpx

from .config import AISettings
from .tokenizer import normalize, tokenize, truncate_tokens


class HashEmbedding:
    """离线可用的确定性 1024 维向量。

    只用于把最小闭环跑通，不具备真实语义能力；生产应换 BGE/千问等 1024 维模型。
    """

    def __init__(self, dim: int = 1024) -> None:
        if dim <= 0:
            raise ValueError("embedding dim must be positive")
        self.dim = dim

    def embed(self, texts: list[str]) -> list[list[float]]:
        return [self._one(text) for text in texts]

    def _one(self, text: str) -> list[float]:
        vector = [0.0] * self.dim
        # 单字 + 相邻二字，让中文短语有最低限度的重叠信号。
        tokens = tokenize(text)
        grams = tokens + ["".join(tokens[i:i + 2]) for i in range(len(tokens) - 1)]
        for token in grams:
            digest = hashlib.blake2b(normalize(token).encode("utf-8"), digest_size=8).digest()
            idx = int.from_bytes(digest[:4], "big") % self.dim
            sign = 1.0 if digest[4] & 1 else -1.0
            vector[idx] += sign
        norm = math.sqrt(sum(v * v for v in vector))
        if norm == 0:
            return vector
        return [v / norm for v in vector]


class OpenAICompatibleEmbedding:
    """OpenAI 兼容 /embeddings 接口，强制校验维度为 1024。"""

    def __init__(self, settings: AISettings) -> None:
        self.settings = settings
        self.dim = settings.embedding_dim

    @property
    def endpoint(self) -> str:
        base = (self.settings.embedding_base_url or "").strip().rstrip("/")
        if base.endswith("/embeddings"):
            return base
        return base + "/embeddings"

    def embed(self, texts: list[str]) -> list[list[float]]:
        if not self.settings.embedding_base_url or not self.settings.embedding_model:
            raise RuntimeError("embedding endpoint is not configured")
        headers = {"Content-Type": "application/json"}
        if self.settings.embedding_api_key:
            headers["Authorization"] = f"Bearer {self.settings.embedding_api_key}"
        vectors: list[list[float]] = []
        # bge-large-zh-v1.5 的上下文上限是 512 token；批量提交也受服务端限制。
        batch_size = max(1, int(self.settings.embedding_batch_size or 8))
        max_tokens = max(1, int(self.settings.embedding_max_tokens or 480))
        for start in range(0, len(texts), batch_size):
            inputs = [
                truncate_tokens(text, max_tokens)[:max_tokens]
                for text in texts[start:start + batch_size]
            ]
            payload = {
                "model": self.settings.embedding_model,
                "input": inputs,
            }
            with httpx.Client(timeout=60.0) as client:
                response = client.post(self.endpoint, json=payload, headers=headers)
                response.raise_for_status()
                data = response.json()["data"]
            vectors.extend(item["embedding"] for item in data)
        if any(len(v) != self.dim for v in vectors):
            raise RuntimeError(f"embedding dimension must be {self.dim}")
        return vectors


def build_embedding(settings: AISettings):
    if settings.embedding_base_url and settings.embedding_model:
        return OpenAICompatibleEmbedding(settings)
    return HashEmbedding(settings.embedding_dim)
