from __future__ import annotations

import logging

from ..chunking import ChildChunk, ParentChunk
from .base import SearchHit

log = logging.getLogger("ai.store.composite")


class CompositeLexicalStore:
    """内存 + ES 双写/双查；单个后端失败不影响另一个。"""

    def __init__(self, stores: list) -> None:
        self.stores = stores

    def upsert_parents(self, parents: list[ParentChunk]) -> None:
        for store in self.stores:
            try:
                store.upsert_parents(parents)
            except Exception:
                log.exception("parent upsert failed: %s", type(store).__name__)

    def upsert_children(self, children: list[ChildChunk]) -> None:
        for store in self.stores:
            try:
                store.upsert_children(children)
            except Exception:
                log.exception("child upsert failed: %s", type(store).__name__)

    def search_lexical(self, query: str, knowledge_id: str | None, limit: int) -> list[SearchHit]:
        merged: dict[str, SearchHit] = {}
        for store in self.stores:
            try:
                hits = store.search_lexical(query, knowledge_id, limit)
            except Exception:
                log.exception("lexical search failed: %s", type(store).__name__)
                continue
            for hit in hits:
                current = merged.get(hit.parent_id)
                if current is None or hit.score > current.score:
                    merged[hit.parent_id] = hit
        return sorted(merged.values(), key=lambda h: h.score, reverse=True)[:limit]

    def get_parents(self, parent_ids: list[str]) -> dict[str, ParentChunk]:
        merged: dict[str, ParentChunk] = {}
        for store in self.stores:
            try:
                merged.update(store.get_parents(parent_ids))
            except Exception:
                log.exception("parent fetch failed: %s", type(store).__name__)
        return merged

    def close(self) -> None:
        for store in self.stores:
            try:
                store.close()
            except Exception:
                pass
