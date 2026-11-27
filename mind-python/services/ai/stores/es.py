from __future__ import annotations

from elasticsearch import Elasticsearch

from ..chunking import ChildChunk, ParentChunk
from .base import SearchHit

_INDEX_MAPPING = {
    "mappings": {
        "properties": {
            "id": {"type": "keyword"},
            "parent_id": {"type": "keyword"},
            "doc_id": {"type": "keyword"},
            "title": {"type": "text"},
            "content": {"type": "text"},
            "knowledge_id": {"type": "keyword"},
            "chunk_type": {"type": "keyword"},
            "token_count": {"type": "integer"},
            "ordinal": {"type": "integer"},
        }
    }
}


class ElasticsearchStore:
    """父子片都写 ES；子片负责召回，父片负责回填上下文。"""

    def __init__(self, url: str, index: str, timeout: float = 1.5) -> None:
        self.index = index
        self.client = Elasticsearch(hosts=[url], request_timeout=timeout)
        if not self.client.ping():
            raise RuntimeError("elasticsearch ping failed")
        if not self.client.indices.exists(index=self.index):
            self.client.indices.create(index=self.index, mappings=_INDEX_MAPPING["mappings"])

    def upsert_parents(self, parents: list[ParentChunk]) -> None:
        for parent in parents:
            self.client.index(
                index=self.index,
                id=parent.id,
                document={
                    "id": parent.id,
                    "parent_id": parent.id,
                    "doc_id": parent.doc_id,
                    "title": parent.title,
                    "content": parent.content,
                    "knowledge_id": parent.knowledge_id,
                    "chunk_type": "parent",
                    "token_count": parent.token_count,
                    "ordinal": parent.ordinal,
                },
            )
        self.client.indices.refresh(index=self.index)

    def upsert_children(self, children: list[ChildChunk]) -> None:
        for child in children:
            self.client.index(
                index=self.index,
                id=child.id,
                document={
                    "id": child.id,
                    "parent_id": child.parent_id,
                    "doc_id": child.doc_id,
                    "title": child.title,
                    "content": child.content,
                    "knowledge_id": child.knowledge_id,
                    "chunk_type": "child",
                    "token_count": child.token_count,
                    "ordinal": child.ordinal,
                },
            )
        self.client.indices.refresh(index=self.index)

    def search_lexical(self, query: str, knowledge_id: str | None, limit: int) -> list[SearchHit]:
        filters = [{"term": {"chunk_type": "child"}}]
        if knowledge_id:
            filters.append({"term": {"knowledge_id": str(knowledge_id)}})
        body = {
            "size": limit,
            "query": {
                "bool": {
                    "filter": filters,
                    "must": [
                        {
                            "multi_match": {
                                "query": query,
                                "fields": ["title^2", "content"],
                                "type": "best_fields",
                            }
                        }
                    ],
                }
            },
            "_source": ["id", "parent_id", "doc_id", "title", "content", "knowledge_id"],
        }
        response = self.client.search(index=self.index, body=body)
        hits: list[SearchHit] = []
        for hit in response["hits"]["hits"]:
            source = hit.get("_source", {})
            hits.append(
                SearchHit(
                    parent_id=source.get("parent_id", ""),
                    doc_id=source.get("doc_id", ""),
                    title=source.get("title", ""),
                    content=source.get("content", ""),
                    score=float(hit.get("_score") or 0.0),
                    source="es",
                    child_ids=[source.get("id", "")],
                )
            )
        return hits

    def get_parents(self, parent_ids: list[str]) -> dict[str, ParentChunk]:
        if not parent_ids:
            return {}
        body = {
            "size": len(parent_ids),
            "query": {
                "bool": {
                    "filter": [
                        {"term": {"chunk_type": "parent"}},
                        {"terms": {"parent_id": parent_ids}},
                    ]
                }
            },
            "_source": ["id", "doc_id", "title", "content", "knowledge_id", "token_count", "ordinal"],
        }
        response = self.client.search(index=self.index, body=body)
        parents: dict[str, ParentChunk] = {}
        for hit in response["hits"]["hits"]:
            source = hit.get("_source", {})
            parent = ParentChunk(
                id=source.get("id", ""),
                doc_id=source.get("doc_id", ""),
                title=source.get("title", ""),
                content=source.get("content", ""),
                token_count=int(source.get("token_count") or 0),
                knowledge_id=str(source.get("knowledge_id", "")),
                ordinal=int(source.get("ordinal") or 0),
            )
            parents[parent.id] = parent
        return parents

    def all_children(self, limit: int = 10000) -> list[ChildChunk]:
        """读取全部子片，用于 Milvus 首次启用时回填向量。"""
        body = {
            "size": limit,
            "query": {"term": {"chunk_type": "child"}},
            "_source": [
                "id", "parent_id", "doc_id", "title", "content",
                "knowledge_id", "token_count", "ordinal",
            ],
        }
        response = self.client.search(index=self.index, body=body)
        children: list[ChildChunk] = []
        for hit in response["hits"]["hits"]:
            source = hit.get("_source", {})
            children.append(
                ChildChunk(
                    id=str(source.get("id", "")),
                    parent_id=str(source.get("parent_id", "")),
                    doc_id=str(source.get("doc_id", "")),
                    title=str(source.get("title", "")),
                    content=str(source.get("content", "")),
                    token_count=int(source.get("token_count") or 0),
                    knowledge_id=str(source.get("knowledge_id", "")),
                    ordinal=int(source.get("ordinal") or 0),
                )
            )
        return [child for child in children if child.id and child.parent_id]

    def close(self) -> None:
        self.client.close()
