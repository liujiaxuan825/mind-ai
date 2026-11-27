from __future__ import annotations

from ..chunking import ChildChunk
from .base import SearchHit


class MilvusVectorStore:
    """Milvus 1024 维子片向量库适配器。

    只有 MILVUS_ENABLED=true 且 Milvus 可连时才启用；否则运行时用内存向量兜底。
    """

    def __init__(self, uri: str, collection: str, dim: int = 1024, timeout: float = 2.0) -> None:
        from pymilvus import DataType, MilvusClient

        self.collection = collection
        self.dim = dim
        self.client = MilvusClient(uri=uri, timeout=timeout)
        # 触发一次轻量请求，连不上就在这里失败，交给上层降级。
        self.client.list_collections()
        if not self.client.has_collection(collection):
            schema = self.client.create_schema(auto_id=False, enable_dynamic_field=False)
            schema.add_field("id", DataType.VARCHAR, is_primary=True, max_length=128)
            schema.add_field("parent_id", DataType.VARCHAR, max_length=128)
            schema.add_field("doc_id", DataType.VARCHAR, max_length=128)
            schema.add_field("title", DataType.VARCHAR, max_length=512)
            schema.add_field("content", DataType.VARCHAR, max_length=65535)
            schema.add_field("knowledge_id", DataType.VARCHAR, max_length=64)
            schema.add_field("token_count", DataType.INT64)
            schema.add_field("ordinal", DataType.INT64)
            schema.add_field("vector", DataType.FLOAT_VECTOR, dim=self.dim)
            index_params = self.client.prepare_index_params()
            index_params.add_index(
                field_name="vector",
                index_type="AUTOINDEX",
                metric_type="COSINE",
            )
            self.client.create_collection(
                collection_name=collection,
                schema=schema,
                index_params=index_params,
            )
        self.client.load_collection(collection)

    def upsert_children(self, children: list[ChildChunk]) -> None:
        if not children:
            return
        rows = [
            {
                "id": child.id,
                "parent_id": child.parent_id,
                "doc_id": child.doc_id,
                "title": child.title[:500],
                "content": child.content,
                "knowledge_id": child.knowledge_id,
                "token_count": child.token_count,
                "ordinal": child.ordinal,
                "vector": child.vector,
            }
            for child in children
            if child.vector
        ]
        if rows:
            self.client.upsert(self.collection, rows)

    def search_vector(
        self, vector: list[float], knowledge_id: str | None, limit: int
    ) -> list[SearchHit]:
        filter_expr = f'knowledge_id == "{knowledge_id}"' if knowledge_id else ""
        results = self.client.search(
            collection_name=self.collection,
            data=[vector],
            filter=filter_expr,
            limit=limit,
            output_fields=["parent_id", "doc_id", "title", "content", "knowledge_id", "id"],
        )
        hits: list[SearchHit] = []
        for group in results:
            for item in group:
                entity = item.get("entity", item)
                hits.append(
                    SearchHit(
                        parent_id=str(entity.get("parent_id", "")),
                        doc_id=str(entity.get("doc_id", "")),
                        title=str(entity.get("title", "")),
                        content=str(entity.get("content", "")),
                        score=float(item.get("distance", 0.0)),
                        source="milvus",
                        child_ids=[str(entity.get("id", ""))],
                    )
                )
        return hits

    def close(self) -> None:
        self.client.close()

    def count(self) -> int:
        # Milvus 2.4 的 get_collection_stats().row_count 在未 compact/load 时可能返回 0，
        # 用聚合查询拿真实行数，避免每次启动都误判为空、重复回填。
        result = self.client.query(
            collection_name=self.collection,
            filter="",
            output_fields=["count(*)"],
        )
        if result:
            row = result[0]
            return int(row.get("count(*)") or 0)
        return 0
