from __future__ import annotations

import logging

from .config import AISettings
from .stores.base import SearchHit

log = logging.getLogger("ai.retriever")


class HybridRetriever:
    """ES 词法 + Milvus/内存向量混合召回，按父片聚合去重后取 top_k。"""

    def __init__(
        self,
        lexical_store,
        vector_store,
        embedder,
        settings: AISettings,
    ) -> None:
        self.lexical_store = lexical_store
        self.vector_store = vector_store
        self.embedder = embedder
        self.settings = settings

    def retrieve(
        self,
        query: str,
        knowledge_id: str | None = None,
        top_k: int | None = None,
    ) -> list[SearchHit]:
        limit = top_k or self.settings.retrieval_top_k
        candidate_k = max(limit, self.settings.retrieval_candidate_k)
        lexical_hits: list[SearchHit] = []
        vector_hits: list[SearchHit] = []

        try:
            lexical_hits = self.lexical_store.search_lexical(query, knowledge_id, candidate_k)
        except Exception:
            log.exception("lexical recall failed")
        try:
            if self.vector_store is not None:
                vector = self.embedder.embed([query])[0]
                vector_hits = self.vector_store.search_vector(vector, knowledge_id, candidate_k)
        except Exception:
            log.exception("vector recall failed")

        candidates: dict[str, dict] = {}
        max_lex = max((h.score for h in lexical_hits), default=0.0) or 1.0
        for hit in lexical_hits:
            item = candidates.setdefault(
                hit.parent_id,
                {"lex": 0.0, "vec": 0.0, "lex_hit": None, "vec_hit": None, "child_ids": set()},
            )
            ratio = hit.score / max_lex
            if ratio >= item["lex"]:
                item["lex"] = ratio
                item["lex_hit"] = hit
            item["child_ids"].update(hit.child_ids or [])

        for hit in vector_hits:
            item = candidates.setdefault(
                hit.parent_id,
                {"lex": 0.0, "vec": 0.0, "lex_hit": None, "vec_hit": None, "child_ids": set()},
            )
            vec_score = max(0.0, hit.score)
            if vec_score >= item["vec"]:
                item["vec"] = vec_score
                item["vec_hit"] = hit
            item["child_ids"].update(hit.child_ids or [])

        parent_ids = list(candidates.keys())
        parents = self.lexical_store.get_parents(parent_ids) if parent_ids else {}

        ranked: list[SearchHit] = []
        for parent_id, item in candidates.items():
            hit = item["lex_hit"] or item["vec_hit"] or SearchHit(
                parent_id=parent_id, doc_id="", title="", content="", score=0.0
            )
            lex_score = item["lex"]
            vec_score = item["vec"]
            if lex_score and vec_score:
                score = (
                    self.settings.lexical_weight * lex_score
                    + self.settings.vector_weight * vec_score
                )
            else:
                score = lex_score or vec_score
            parent = parents.get(parent_id)
            ranked.append(
                SearchHit(
                    parent_id=parent_id,
                    doc_id=parent.doc_id if parent else hit.doc_id,
                    title=parent.title if parent else hit.title,
                    content=parent.content if parent else hit.content,
                    score=score,
                    source="hybrid",
                    child_ids=sorted(item["child_ids"]),
                )
            )
        ranked.sort(key=lambda h: h.score, reverse=True)
        return ranked[:limit]
