from __future__ import annotations

from langchain_core.tools import tool

from .retrieval import HybridRetriever
from .stores.base import SearchHit


def build_retrieval_tools(retriever: HybridRetriever):
    """LangChain 工具定义，供后续 LLM tool-calling 使用。

    当前没有配置 LLM 时，研究子图会确定性地调用这两个工具；接入 LLM 后可直接
    把它们挂到 ToolNode，不需要再改检索层。
    """

    @tool("search_child_chunks")
    def search_child_chunks(query: str, knowledge_id: str = "", top_k: int = 5) -> list[dict]:
        """用混合检索召回子片，按 parent_id 聚合后返回顶部结果。"""
        hits = retriever.retrieve(query, knowledge_id or None, top_k)
        return [hit.to_dict() for hit in hits]

    @tool("retrieve_parent_chunks")
    def retrieve_parent_chunks(parent_ids: list[str]) -> list[dict]:
        """按 parent_id 回填完整父片，供回答阶段使用。"""
        parents = retriever.lexical_store.get_parents(parent_ids)
        return [
            {
                "parent_id": parent.id,
                "doc_id": parent.doc_id,
                "title": parent.title,
                "content": parent.content,
                "token_count": parent.token_count,
            }
            for parent in parents.values()
        ]

    return search_child_chunks, retrieve_parent_chunks


def hits_from_tool(payload: list[dict]) -> list[SearchHit]:
    return [
        SearchHit(
            parent_id=str(item.get("parent_id", "")),
            doc_id=str(item.get("doc_id", "")),
            title=str(item.get("title", "")),
            content=str(item.get("content", "")),
            score=float(item.get("score") or 0.0),
            source=str(item.get("source") or "tool"),
            child_ids=list(item.get("child_ids") or []),
        )
        for item in payload
        if item.get("parent_id")
    ]
