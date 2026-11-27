from __future__ import annotations

import logging
import threading
from dataclasses import dataclass, field

from langgraph.checkpoint.memory import MemorySaver
from langgraph.checkpoint.postgres import PostgresSaver
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool

from .budget import Budget
from .chat_memory import ChatMemory
from .chunking import ParentChildChunker
from .config import AISettings
from .embeddings import build_embedding
from .graph.main import build_agent_graph
from .indexing import index_document
from .llm import build_answerer, stream_text
from .planner import QueryPlanner
from .postgres_memory import PostgresChatMemory
from .retrieval import HybridRetriever
from .stores.composite import CompositeLexicalStore
from .stores.es import ElasticsearchStore
from .stores.memory import InMemoryStore
from .stores.milvus import MilvusVectorStore

log = logging.getLogger("ai.runtime")


@dataclass
class AgentResult:
    text: str
    evidence: list[dict] = field(default_factory=list)
    sub_questions: list[str] = field(default_factory=list)
    budget: dict = field(default_factory=dict)
    needs_clarification: bool = False


class AgentRuntime:
    """装配一次进程内可用的 RAG/Agent 运行时。

    - ES 可用：父片和子片都写 ES，词法召回走 ES；
    - Milvus 可用：子片向量再写一份，向量召回走 Milvus；
    - 任一外部后端不可用：自动降级到进程内存，不让整个服务起不来。
    """

    def __init__(self, settings: AISettings | None = None) -> None:
        self.settings = settings or AISettings()
        self.chunker = ParentChildChunker(
            self.settings.parent_min_tokens,
            self.settings.parent_max_tokens,
            self.settings.child_min_tokens,
            self.settings.child_max_tokens,
        )
        self.embedder = build_embedding(self.settings)
        self.memory_store = InMemoryStore()
        self.lexical_stores = [self.memory_store]
        self.vector_store = self.memory_store
        self.es_store = None
        self.backfilled_children = 0
        self.degraded: list[str] = []

        if self.settings.es_enabled:
            try:
                self.es_store = ElasticsearchStore(
                    self.settings.es_url,
                    self.settings.es_index,
                    self.settings.es_timeout_seconds,
                )
                self.lexical_stores.append(self.es_store)
            except Exception as exc:
                self.degraded.append(f"elasticsearch: {exc}")
                log.warning("Elasticsearch unavailable, using memory lexical store: %s", exc)

        if self.settings.milvus_enabled:
            try:
                self.vector_store = MilvusVectorStore(
                    self.settings.milvus_uri,
                    self.settings.milvus_collection,
                    self.settings.embedding_dim,
                    self.settings.milvus_timeout_seconds,
                )
            except Exception as exc:
                self.degraded.append(f"milvus: {exc}")
                log.warning("Milvus unavailable, using memory vector store: %s", exc)

        if len(self.lexical_stores) == 1:
            self.lexical_store = self.memory_store
        else:
            self.lexical_store = CompositeLexicalStore(self.lexical_stores)
        self.retriever = HybridRetriever(
            self.lexical_store,
            self.vector_store,
            self.embedder,
            self.settings,
        )
        self.answerer = build_answerer(self.settings)
        self.planner = QueryPlanner(self.settings.max_sub_questions)
        self.checkpointer = MemorySaver()
        self.history = ChatMemory()
        self.checkpoint_pool: ConnectionPool | None = None
        self._index_lock = threading.Lock()

        if self.settings.postgres_enabled and self.settings.postgres_dsn:
            try:
                history = PostgresChatMemory(
                    self.settings.postgres_dsn,
                    self.settings.postgres_pool_min,
                    self.settings.postgres_pool_max,
                )
                pool = ConnectionPool(
                    self.settings.postgres_dsn,
                    min_size=self.settings.postgres_pool_min,
                    max_size=self.settings.postgres_pool_max,
                    kwargs={
                        "autocommit": True,
                        "prepare_threshold": 0,
                        "row_factory": dict_row,
                    },
                    open=False,
                    timeout=5,
                )
                pool.open(wait=True, timeout=5)
                checkpointer = PostgresSaver(pool)
                checkpointer.setup()
                self.history = history
                self.checkpointer = checkpointer
                self.checkpoint_pool = pool
                log.info("PostgreSQL chat history and LangGraph checkpoint enabled")
            except Exception as exc:
                # 数据库不可用时不能拖垮整个知识库服务，退回进程内存储并暴露降级项。
                for candidate in (locals().get("history"), locals().get("pool")):
                    try:
                        if candidate is not None and hasattr(candidate, "close"):
                            candidate.close()
                    except Exception:
                        pass
                self.history = ChatMemory()
                self.checkpointer = MemorySaver()
                self.checkpoint_pool = None
                self.degraded.append(f"postgres: {exc}")
                log.warning("PostgreSQL unavailable, using in-memory chat/checkpoint: %s", exc)

        # 首次启用 Milvus 时，ES 里可能已有父/子片但没有向量，自动回填一次。
        if self.vector_store is not self.memory_store and self.es_store is not None:
            try:
                if self.vector_store.count() == 0:
                    self.backfilled_children = self.backfill_vectors(force=True)
                    log.info("Milvus 首次启用，已从 ES 回填 %d 条子片向量", self.backfilled_children)
            except Exception as exc:
                self.degraded.append(f"milvus backfill: {exc}")
                log.warning("Milvus 向量回填失败: %s", exc)

    def backfill_vectors(self, force: bool = False) -> int:
        """把 ES 中已有子片重新向量化写入 Milvus。"""
        if self.es_store is None or self.vector_store is self.memory_store:
            return 0
        if not force and self.vector_store.count() > 0:
            return 0
        children = self.es_store.all_children()
        if not children:
            return 0
        vectors = self.embedder.embed([child.content for child in children])
        for child, vector in zip(children, vectors):
            child.vector = vector
        self.vector_store.upsert_children(children)
        return len(children)

    def index(
        self,
        doc_id: str,
        title: str,
        content: str,
        knowledge_id: str,
    ):
        with self._index_lock:
            bundle = index_document(
                doc_id=doc_id,
                title=title,
                content=content,
                knowledge_id=knowledge_id,
                store=self.lexical_store,
                embedder=self.embedder,
                chunker=self.chunker,
            )
            if self.vector_store is not self.memory_store:
                self.vector_store.upsert_children(bundle.children)
            return bundle

    def seed_demo(self) -> dict:
        from .demo_corpus import DEMO_DOCS

        parents = children = 0
        for doc in DEMO_DOCS:
            bundle = self.index(
                doc_id=doc["id"],
                title=doc["title"],
                content=doc["content"],
                knowledge_id=doc["knowledge_id"],
            )
            parents += bundle.parent_count
            children += bundle.child_count
        return {"documents": len(DEMO_DOCS), "parents": parents, "children": children}

    def retrieve(self, query: str, knowledge_id: str | None = None, top_k: int | None = None):
        return self.retriever.retrieve(query, knowledge_id, top_k)

    def delete_window(self, windows_id: str) -> None:
        self.history.delete_window(windows_id)
        if hasattr(self.checkpointer, "delete_thread"):
            try:
                self.checkpointer.delete_thread(windows_id)
            except Exception:
                log.warning("checkpoint delete failed for thread %s", windows_id, exc_info=True)

    def close(self) -> None:
        if hasattr(self.history, "close"):
            try:
                self.history.close()
            except Exception:
                log.warning("chat history pool close failed", exc_info=True)
        if self.checkpoint_pool is not None:
            try:
                self.checkpoint_pool.close()
            except Exception:
                log.warning("checkpoint pool close failed", exc_info=True)

    def run(
        self,
        question: str,
        windows_id: str,
        knowledge_id: str | None = None,
        history_summary: str = "",
    ) -> AgentResult:
        budget = Budget(
            self.settings.max_tool_calls,
            self.settings.max_iterations,
            self.settings.recursion_limit,
        )
        graph = build_agent_graph(
            retriever=self.retriever,
            answerer=self.answerer,
            planner=self.planner,
            budget=budget,
            top_k=self.settings.retrieval_top_k,
            evidence_token_budget=self.settings.evidence_token_budget,
            max_sub_questions=self.settings.max_sub_questions,
            checkpointer=self.checkpointer,
        )
        result = graph.invoke(
            {
                "question": question,
                "knowledge_id": knowledge_id,
                "history_summary": history_summary,
                "sub_answers": [],
                "evidence": [],
                "retrieval_keys": [],
            },
            config={
                "recursion_limit": self.settings.recursion_limit,
                "configurable": {"thread_id": windows_id},
            },
        )
        text = result.get("answer") or result.get("clarification") or ""
        return AgentResult(
            text=text,
            evidence=result.get("evidence", []),
            sub_questions=result.get("sub_questions", []),
            budget=result.get("budget", budget.snapshot()),
            needs_clarification=bool(result.get("needs_clarification") and not result.get("answer")),
        )

    def stream(
        self,
        question: str,
        windows_id: str,
        knowledge_id: str | None = None,
        history_summary: str = "",
    ):
        """按 token 流式运行同一张 Agent graph。

        优先消费节点通过 get_stream_writer() 写出的 custom token 事件；
        如果整轮没有输出 token（例如澄清/兜底），最后再把最终答案按标点切块输出。
        """
        budget = Budget(
            self.settings.max_tool_calls,
            self.settings.max_iterations,
            self.settings.recursion_limit,
        )
        graph = build_agent_graph(
            retriever=self.retriever,
            answerer=self.answerer,
            planner=self.planner,
            budget=budget,
            top_k=self.settings.retrieval_top_k,
            evidence_token_budget=self.settings.evidence_token_budget,
            max_sub_questions=self.settings.max_sub_questions,
            checkpointer=self.checkpointer,
        )
        inputs = {
            "question": question,
            "knowledge_id": knowledge_id,
            "history_summary": history_summary,
            "sub_answers": [],
            "evidence": [],
            "retrieval_keys": [],
        }
        config = {
            "recursion_limit": self.settings.recursion_limit,
            "configurable": {"thread_id": windows_id},
        }

        emitted = False
        final_state: dict = {}
        # 单问题会进入 research 子图生成答案；只有 subgraphs=True 才能把子图
        # finalize 里 get_stream_writer() 的 token 实时冒泡到父图。否则父图收不到
        # custom 事件，只能在整轮结束后按标点切块，看起来就像“一次性全量返回”。
        for item in graph.stream(
            inputs,
            config=config,
            stream_mode=["custom", "values"],
            subgraphs=True,
        ):
            if len(item) == 3:
                namespace, mode, payload = item
            else:
                namespace, mode, payload = (), item[0], item[1]
            if mode == "custom":
                text = ""
                if isinstance(payload, dict) and payload.get("type") == "token":
                    text = str(payload.get("text") or "")
                if text:
                    emitted = True
                    yield text
            elif mode == "values" and isinstance(payload, dict) and namespace == ():
                # 只取父图状态；research 子图的 values 不包含最终 answer。
                final_state = payload

        if not emitted:
            text = final_state.get("answer") or final_state.get("clarification") or ""
            if text:
                yield from stream_text(text)
