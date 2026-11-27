from __future__ import annotations

import math

from ..chunking import ChildChunk, ParentChunk
from ..tokenizer import normalize, tokenize
from .base import SearchHit


class InMemoryStore:
    """测试/无 Milvus/无 ES 时的兜底实现，词法 + 向量都能查。"""

    def __init__(self) -> None:
        self.parents: dict[str, ParentChunk] = {}
        self.children: dict[str, ChildChunk] = {}

    def upsert_parents(self, parents: list[ParentChunk]) -> None:
        for parent in parents:
            self.parents[parent.id] = parent

    def upsert_children(self, children: list[ChildChunk]) -> None:
        for child in children:
            self.children[child.id] = child
            # 父片里保存子片，方便调试和父子回填。
            parent = self.parents.get(child.parent_id)
            if parent and child.id not in parent.child_ids:
                parent.child_ids.append(child.id)
                parent.children.append(child)

    def search_lexical(self, query: str, knowledge_id: str | None, limit: int) -> list[SearchHit]:
        query_tokens = {t for t in tokenize(query) if t.strip()}
        if not query_tokens:
            return []
        scored: list[SearchHit] = []
        for child in self.children.values():
            if knowledge_id and str(child.knowledge_id) != str(knowledge_id):
                continue
            content_tokens = set(tokenize(child.content))
            title_tokens = set(tokenize(child.title))
            overlap = len(query_tokens & content_tokens)
            title_overlap = len(query_tokens & title_tokens)
            if overlap == 0 and title_overlap == 0:
                continue
            score = (overlap / math.sqrt(max(1, len(query_tokens))) + title_overlap * 1.5)
            scored.append(
                SearchHit(
                    parent_id=child.parent_id,
                    doc_id=child.doc_id,
                    title=child.title,
                    content=child.content,
                    score=score,
                    source="lexical",
                    child_ids=[child.id],
                )
            )
        scored.sort(key=lambda h: h.score, reverse=True)
        return scored[:limit]

    def search_vector(
        self, vector: list[float], knowledge_id: str | None, limit: int
    ) -> list[SearchHit]:
        scored: list[SearchHit] = []
        norm_q = math.sqrt(sum(v * v for v in vector))
        if norm_q == 0:
            return []
        for child in self.children.values():
            if knowledge_id and str(child.knowledge_id) != str(knowledge_id):
                continue
            if not child.vector:
                continue
            norm_c = math.sqrt(sum(v * v for v in child.vector))
            if norm_c == 0:
                continue
            cosine = sum(a * b for a, b in zip(vector, child.vector)) / (norm_q * norm_c)
            scored.append(
                SearchHit(
                    parent_id=child.parent_id,
                    doc_id=child.doc_id,
                    title=child.title,
                    content=child.content,
                    score=max(0.0, cosine),
                    source="vector",
                    child_ids=[child.id],
                )
            )
        scored.sort(key=lambda h: h.score, reverse=True)
        return scored[:limit]

    def get_parents(self, parent_ids: list[str]) -> dict[str, ParentChunk]:
        return {
            pid: self.parents[pid]
            for pid in parent_ids
            if pid in self.parents
        }

    def close(self) -> None:
        return None
