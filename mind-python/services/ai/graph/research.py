from __future__ import annotations

import logging

from langgraph.graph import END, START, StateGraph

from ..budget import Budget
from ..tokenizer import count_tokens, normalize, truncate_tokens
from ..tools import build_retrieval_tools, hits_from_tool
from .state import ResearchState, merge_evidence
from .streaming import stream_answer_tokens

log = logging.getLogger("ai.graph.research")


def _dedupe_evidence(evidence: list[dict]) -> list[dict]:
    return merge_evidence([], evidence)


def _compress(evidence: list[dict], token_budget: int) -> tuple[list[dict], str]:
    evidence = _dedupe_evidence(evidence)
    if not evidence:
        return [], ""
    per_item = max(120, token_budget // max(1, min(len(evidence), 4)))
    compressed = []
    texts = []
    for item in evidence:
        copy = dict(item)
        copy["content"] = truncate_tokens(str(copy.get("content", "")), per_item)
        compressed.append(copy)
        texts.append(f"[{copy.get('title', '资料')}] {copy['content']}")
    return compressed, "\n\n".join(texts)


def build_research_graph(
    retriever,
    answerer,
    budget: Budget,
    top_k: int = 5,
    evidence_token_budget: int = 2200,
):
    graph = StateGraph(ResearchState)
    search_child_chunks, retrieve_parent_chunks = build_retrieval_tools(retriever)

    def retrieve(state: ResearchState) -> dict:
        question = state.get("question", "")
        knowledge_id = state.get("knowledge_id")
        key = f"{knowledge_id or '*'}|{normalize(question)}"
        if key in state.get("retrieval_keys", []):
            return {"enough": True}
        if not budget.reserve_tool():
            log.warning("tool budget exhausted: %s", budget.snapshot())
            return {"enough": False}

        raw_hits = search_child_chunks.invoke(
            {"query": question, "knowledge_id": knowledge_id or "", "top_k": top_k}
        )
        hits = hits_from_tool(raw_hits)
        return {
            "evidence": [hit.to_dict() for hit in hits],
            "retrieval_keys": [key],
            "enough": bool(hits),
        }

    def compress(state: ResearchState) -> dict:
        evidence, compressed = _compress(
            state.get("evidence", []), evidence_token_budget
        )
        iterations = int(state.get("iterations", 0)) + 1
        budget.tick_iteration()
        max_score = max((float(e.get("score") or 0) for e in evidence), default=0.0)
        enough = bool(evidence) and (max_score >= 0.12 or len(evidence) >= 2)
        return {
            "evidence": evidence,
            "compressed": compressed,
            "enough": enough,
            "iterations": iterations,
        }

    def route_after_compress(state: ResearchState) -> str:
        if not state.get("enough") and budget.can_take_tool() and budget.can_iterate():
            return "retrieve"
        return "finalize"

    def finalize(state: ResearchState) -> dict:
        if state.get("stream_answer"):
            answer = stream_answer_tokens(
                answerer,
                state.get("question", ""),
                state.get("evidence", []),
                state.get("history_summary", ""),
            )
        else:
            answer = answerer.answer(
                state.get("question", ""),
                state.get("evidence", []),
                state.get("history_summary", ""),
            )
        return {"answer": answer}

    graph.add_node("retrieve", retrieve)
    graph.add_node("compress", compress)
    graph.add_node("finalize", finalize)
    graph.add_edge(START, "retrieve")
    graph.add_edge("retrieve", "compress")
    graph.add_conditional_edges(
        "compress",
        route_after_compress,
        {"retrieve": "retrieve", "finalize": "finalize"},
    )
    graph.add_edge("finalize", END)
    return graph.compile()
