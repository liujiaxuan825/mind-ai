"""Mind AI 服务入口。

当前实现的是一个可运行的最小闭环：
- 父子切片（父片 2000-4000 token，子片 500-800 token，子片不跨父片）
- 父片/子片写 ES，子片向量写 Milvus（不可用时自动降级内存）
- 混合召回（ES 词法 + 向量），按 parent_id 聚合去重后取 top5
- LangGraph 主图：改写 -> Send 并行子问题 -> 检索/压缩/再检索 -> 合成
- 三重预算：工具调用 / 迭代轮次 / 递归上限
- 流式返回前端
- Chat 历史与 LangGraph checkpoint 默认落 PostgreSQL（数据库不可用时退回进程内）

PostgreSQL 表：`mind_history_list` / `mind_chat_history`，以及 LangGraph 的
`checkpoints` / `checkpoint_blobs` / `checkpoint_writes` / `checkpoint_migrations`。
"""

from __future__ import annotations

import asyncio
import logging
from contextlib import asynccontextmanager
from typing import Any

import uvicorn
from fastapi import FastAPI, Header, HTTPException, Query, Request
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from common.config import get_settings
from common.logging_setup import setup_logging
from .config import AISettings
from .indexer import DocumentIndexWorker
from .runtime import AgentRuntime

log = logging.getLogger("ai.main")


@asynccontextmanager
async def lifespan(app: FastAPI):
    base_settings = get_settings()
    runtime = AgentRuntime(AISettings())
    worker = DocumentIndexWorker(runtime, base_settings)
    app.state.runtime = runtime
    app.state.indexer = worker

    async def run_indexer():
        try:
            await worker.start()
        except Exception as exc:
            worker.state["lastError"] = str(exc)
            log.exception("文档索引消费者启动失败，/api/ai/index 仍可手动写入")

    indexer_task = asyncio.create_task(run_indexer())
    log.info("AI runtime ready, degraded=%s", runtime.degraded)
    yield
    await worker.stop()
    indexer_task.cancel()
    try:
        await indexer_task
    except asyncio.CancelledError:
        pass
    runtime.lexical_store.close()
    if runtime.vector_store is not runtime.memory_store:
        runtime.vector_store.close()
    runtime.close()


app = FastAPI(title="Mind AI Service", version="0.2.0", lifespan=lifespan)


def _runtime(request: Request) -> AgentRuntime:
    return request.app.state.runtime


def _ok(data: Any) -> dict:
    return {"code": 200, "message": "success", "data": data}


def _user_id(raw: str | None) -> int:
    try:
        return int(raw or 0)
    except (TypeError, ValueError):
        return 0


@app.get("/health")
async def health() -> dict:
    return {"status": "ok", "service": "mind-ai-service", "stage": "agent"}


@app.get("/api/ai/health")
async def ai_health(request: Request) -> dict:
    rt = _runtime(request)
    return {
        "status": "ok",
        "service": "mind-ai-service",
        "degraded": rt.degraded,
        "stores": {
            "lexical": type(rt.lexical_store).__name__,
            "vector": type(rt.vector_store).__name__,
            "milvus_enabled": rt.settings.milvus_enabled,
            "vector_count": rt.vector_store.count() if hasattr(rt.vector_store, "count") else None,
            "backfilled_children": rt.backfilled_children,
        },
        "persistence": {
            "history": type(rt.history).__name__,
            "checkpointer": type(rt.checkpointer).__name__,
            "postgres_enabled": rt.settings.postgres_enabled,
        },
        "embedding": {
            "dim": rt.settings.embedding_dim,
            "provider": type(rt.embedder).__name__,
        },
        "retrieval": {
            "top_k": rt.settings.retrieval_top_k,
            "lexical_weight": rt.settings.lexical_weight,
            "vector_weight": rt.settings.vector_weight,
        },
        "graph": {
            "max_tool_calls": rt.settings.max_tool_calls,
            "max_iterations": rt.settings.max_iterations,
            "recursion_limit": rt.settings.recursion_limit,
        },
        "indexer": request.app.state.indexer.state,
    }


@app.post("/api/ai/chat")
async def chat(
    request: Request,
    windowsId: str = Query(...),
    ask: str = Query(...),
    knowledgeId: str | None = Query(None),
    user_id: str | None = Header(None, alias="userId"),
):
    question = (ask or "").strip()
    if not question:
        raise HTTPException(status_code=400, detail="问题不能为空")

    rt = _runtime(request)
    uid = _user_id(user_id)
    rt.history.ensure_window(windowsId, uid)
    # 先取上一轮摘要，再把本轮问题写入历史。
    history_summary = rt.history.summary(windowsId)
    rt.history.add_message(windowsId, "USER", question, uid)

    try:
        # 真正的 token 级流式：graph.stream 里由 smalltalk / research finalize /
        # aggregate_answers 通过 writer 把模型输出逐段推进来。
        def generate():
            parts: list[str] = []
            try:
                for token in rt.stream(
                    question,
                    windowsId,
                    knowledgeId,
                    history_summary,
                ):
                    if not token:
                        continue
                    parts.append(token)
                    yield token
            except Exception as exc:
                log.exception("agent stream failed")
                message = f"\n\n[回答生成失败：{exc}]"
                parts.append(message)
                yield message
            finally:
                text = "".join(parts).strip() or "没有生成答案。"
                try:
                    rt.history.add_message(windowsId, "AI", text, uid)
                except Exception:
                    log.exception("save AI message failed")

        return StreamingResponse(
            generate(),
            media_type="text/plain; charset=utf-8",
            headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
        )
    except Exception as exc:
        log.exception("agent stream setup failed")
        raise HTTPException(status_code=500, detail=f"Agent 运行失败：{exc}") from exc


@app.post("/api/ai/history/list")
async def history_list(request: Request, user_id: str | None = Header(None, alias="userId")):
    return _ok(_runtime(request).history.list_windows(_user_id(user_id)))


@app.post("/api/ai/history")
async def history(
    request: Request,
    windowsId: str = Query(...),
):
    return _ok(_runtime(request).history.history(windowsId))


@app.post("/api/ai/create/newChatWindow/{windowsId}")
async def create_window(
    request: Request,
    windowsId: str,
    user_id: str | None = Header(None, alias="userId"),
):
    _runtime(request).history.ensure_window(windowsId, _user_id(user_id))
    return _ok(None)


@app.delete("/api/ai/deleteChatWindow/{windowsId}")
async def delete_window(request: Request, windowsId: str):
    _runtime(request).delete_window(windowsId)
    return _ok(None)


@app.post("/api/ai/retrieve")
async def retrieve(
    request: Request,
    query: str = Query(...),
    knowledgeId: str | None = Query(None),
    topK: int = Query(5, ge=1, le=20),
):
    hits = _runtime(request).retrieve(query, knowledgeId, topK)
    return _ok(
        [
            {
                "parentId": hit.parent_id,
                "docId": hit.doc_id,
                "title": hit.title,
                "content": hit.content,
                "score": hit.score,
                "source": hit.source,
                "childIds": hit.child_ids or [],
            }
            for hit in hits
        ]
    )


class IndexRequest(BaseModel):
    docId: str = Field(..., min_length=1, max_length=128)
    title: str = ""
    content: str = Field(..., min_length=1)
    knowledgeId: str = Field(..., min_length=1, max_length=64)


@app.post("/api/ai/index")
async def index_document(request: Request, body: IndexRequest):
    bundle = _runtime(request).index(
        body.docId, body.title, body.content, body.knowledgeId
    )
    return _ok(
        {
            "docId": bundle.doc_id,
            "parents": bundle.parent_count,
            "children": bundle.child_count,
        }
    )


@app.post("/api/ai/demo/seed")
async def seed_demo(request: Request):
    return _ok(_runtime(request).seed_demo())


@app.post("/api/ai/reindex")
async def reindex(request: Request):
    runtime = _runtime(request)
    count = runtime.backfill_vectors(force=True)
    return _ok({"indexedChildren": count, "vectorCount": runtime.vector_store.count() if hasattr(runtime.vector_store, "count") else None})


@app.get("/")
async def root() -> dict:
    return {
        "service": "mind-ai-service",
        "implemented": [
            "parent-child chunking",
            "hybrid retrieval",
            "langgraph fan-out",
            "streaming chat",
            "in-memory chat history",
        ],
        "degraded_note": "Milvus 未启动时自动使用内存向量库；生产需启用 MILVUS_ENABLED=true",
    }


if __name__ == "__main__":
    settings = get_settings()
    setup_logging()
    uvicorn.run(
        "services.ai.main:app",
        host=settings.bind_host,
        port=settings.ai_health_port,
        log_level=settings.log_level.lower(),
    )
