from __future__ import annotations

from dataclasses import asdict, dataclass
from typing import Protocol

from ..chunking import ChildChunk, ParentChunk


@dataclass
class SearchHit:
    parent_id: str
    doc_id: str
    title: str
    content: str
    score: float
    source: str = "memory"
    child_ids: list[str] | None = None

    def to_dict(self) -> dict:
        return asdict(self)


class LexicalStore(Protocol):
    def upsert_parents(self, parents: list[ParentChunk]) -> None: ...
    def upsert_children(self, children: list[ChildChunk]) -> None: ...
    def search_lexical(self, query: str, knowledge_id: str | None, limit: int) -> list[SearchHit]: ...
    def get_parents(self, parent_ids: list[str]) -> dict[str, ParentChunk]: ...
    def close(self) -> None: ...


class VectorStore(Protocol):
    def upsert_children(self, children: list[ChildChunk]) -> None: ...
    def search_vector(
        self, vector: list[float], knowledge_id: str | None, limit: int
    ) -> list[SearchHit]: ...
    def close(self) -> None: ...
