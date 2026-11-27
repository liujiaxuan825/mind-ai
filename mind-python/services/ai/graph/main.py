from __future__ import annotations

import logging

from langgraph.checkpoint.memory import MemorySaver
from langgraph.graph import END, START, StateGraph
from langgraph.types import Send

from ..budget import Budget
from ..planner import QueryPlanner
from .research import build_research_graph
from .streaming import stream_answer_tokens
from .state import (
    AgentState,
    RESET_ANSWERS,
    RESET_EVIDENCE,
    RESET_KEYS,
    merge_evidence,
)

log = logging.getLogger("ai.graph.main")


def build_agent_graph(
    retriever,
    answerer,
    planner: QueryPlanner,
    budget: Budget,
    top_k: int = 5,
    evidence_token_budget: int = 2200,
    max_sub_questions: int = 4,
    checkpointer=None,
):
    research = build_research_graph(
        retriever=retriever,
        answerer=answerer,
        budget=budget,
        top_k=top_k,
        evidence_token_budget=evidence_token_budget,
    )
    graph = StateGraph(AgentState)

    def start_turn(state: AgentState) -> dict:
        """同一 thread_id 的每一轮先清空上一轮的召回/子答案。"""
        return {
            "evidence": [{"__reset__": RESET_EVIDENCE}],
            "retrieval_keys": [RESET_KEYS],
            "sub_answers": [RESET_ANSWERS],
            "agent_answers": [{"__reset__": RESET_ANSWERS}],
        }

    def summarize_history(state: AgentState) -> dict:
        # 当前历史摘要由 ChatMemory 维护；这里做长度收敛，后续可替换成 LLM 摘要节点。
        return {"history_summary": (state.get("history_summary") or "")[-900:]}

    def rewrite_query(state: AgentState) -> dict:
        question = state.get("question", "")
        history = state.get("history_summary", "")

        # 父 Agent 的第一道判断：让模型理解整句话的意图，而不是用关键词猜。
        # chat -> 直接进入 smalltalk；retrieval -> 进入检索子图。
        analyzer = getattr(answerer, "analyze_query", None)
        analysis = None
        if analyzer is not None:
            try:
                analysis = analyzer(question, history)
            except Exception as exc:
                log.warning("query analyze failed, falling back to planner: %s", exc)

        if analysis and analysis.get("intent") == "chat":
            return {
                "intent": "chat",
                "rewritten": analysis.get("rewritten") or question,
                "sub_questions": [],
                "needs_clarification": False,
                "clarification": "",
            }

        if analysis and analysis.get("intent") == "retrieval":
            rewritten = analysis.get("rewritten") or question
            if analysis.get("multi"):
                sub_questions = analysis.get("sub_questions") or []
                if not sub_questions:
                    # 模型判断有多个问题但没给拆问时，用规则 planner 兜底拆问。
                    sub_questions = planner.plan(rewritten, history).sub_questions
            else:
                # 只有一个问题就只检索一次，忽略模型额外扩写的同义子问题。
                sub_questions = [rewritten]
            return {
                "intent": "retrieval",
                "rewritten": rewritten,
                "sub_questions": sub_questions[:max_sub_questions],
                "needs_clarification": False,
                "clarification": "",
            }

        plan = planner.plan(question, history)
        return {
            "intent": "retrieval",
            "rewritten": plan.rewritten,
            "sub_questions": plan.sub_questions,
            "needs_clarification": plan.needs_clarification,
            "clarification": plan.clarification,
        }

    def route_after_rewrite(state: AgentState):
        if state.get("intent") == "chat":
            return "smalltalk"
        if state.get("needs_clarification"):
            return "request_clarification"
        questions = state.get("sub_questions") or []
        if not questions:
            return "request_clarification"
        # 只有一个子问题时，检索子图直接边生成边推进 token；
        # 多个子问题并行时，分支里的 token 会交错，改为只在最后的汇总答案上流式输出。
        stream_sub_answer = len(questions[:max_sub_questions]) == 1
        return [
            Send(
                "research",
                {
                    "question": question,
                    "question_index": index,
                    "knowledge_id": state.get("knowledge_id"),
                    "history_summary": state.get("history_summary", ""),
                    "retrieval_keys": [],
                    "evidence": [],
                    "iterations": 0,
                    "enough": False,
                    "compressed": "",
                    "answer": "",
                    "stream_answer": stream_sub_answer,
                },
            )
            for index, question in enumerate(questions[:max_sub_questions])
        ]

    def run_subquestion(payload: dict) -> dict:
        """并行子问题通过 Send 进入这里。

        子图会返回完整的 ResearchState（含 question 等键），如果直接把它挂成父图节点，
        多个并行分支同时写父图的 question 会触发 InvalidUpdateError。这里只回传父图
        允许合并的三个键：evidence / retrieval_keys / sub_answers。
        """
        result = research.invoke(
            {
                "question": payload.get("question", ""),
                "question_index": payload.get("question_index", 0),
                "knowledge_id": payload.get("knowledge_id"),
                "history_summary": payload.get("history_summary", ""),
                "retrieval_keys": [],
                "evidence": [],
                "iterations": 0,
                "enough": False,
                "compressed": "",
                "answer": "",
                "stream_answer": bool(payload.get("stream_answer")),
            }
        )
        answer = result.get("answer", "")
        return {
            "evidence": result.get("evidence", []),
            "retrieval_keys": result.get("retrieval_keys", []),
            "sub_answers": [answer] if answer else [],
            "agent_answers": [
                {
                    "index": int(payload.get("question_index", 0)),
                    "question": payload.get("question", ""),
                    "answer": answer,
                    "contexts": result.get("evidence", []),
                }
            ] if answer else [],
        }

    def request_clarification(state: AgentState) -> dict:
        return {
            "answer": state.get("clarification") or "请补充更具体的问题。",
            "needs_clarification": True,
        }

    def smalltalk(state: AgentState) -> dict:
        """普通交流：不进入检索，模型生成过程直接流式输出。"""
        answer = stream_answer_tokens(
            answerer,
            state.get("question", ""),
            [],
            state.get("history_summary", ""),
            mode="chat",
        )
        return {"answer": answer, "budget": budget.snapshot()}

    def aggregate_answers(state: AgentState) -> dict:
        evidence = merge_evidence([], state.get("evidence", []))
        agent_answers = sorted(
            state.get("agent_answers", []),
            key=lambda item: int(item.get("index") or 0),
        )
        answers = [str(item.get("answer", "")) for item in agent_answers if item.get("answer")]
        if not answers:
            answers = state.get("sub_answers", [])
        # 只有一个子问题时，子图已经边生成边流式输出，没必要再合成一次。
        if len(answers) == 1:
            return {
                "answer": answers[0],
                "evidence": evidence,
                "budget": budget.snapshot(),
            }
        answer = stream_answer_tokens(
            answerer,
            state.get("question", ""),
            evidence,
            state.get("history_summary", ""),
            answers or None,
        )
        return {
            "answer": answer,
            "evidence": evidence,
            "budget": budget.snapshot(),
        }

    graph.add_node("start_turn", start_turn)
    graph.add_node("summarize_history", summarize_history)
    graph.add_node("rewrite_query", rewrite_query)
    graph.add_node("request_clarification", request_clarification)
    graph.add_node("smalltalk", smalltalk)
    graph.add_node("research", run_subquestion)
    graph.add_node("aggregate_answers", aggregate_answers)

    graph.add_edge(START, "start_turn")
    graph.add_edge("start_turn", "summarize_history")
    graph.add_edge("summarize_history", "rewrite_query")
    graph.add_conditional_edges(
        "rewrite_query",
        route_after_rewrite,
        {"request_clarification": "request_clarification", "smalltalk": "smalltalk", "research": "research"},
    )
    graph.add_edge("request_clarification", END)
    graph.add_edge("smalltalk", END)
    graph.add_edge("research", "aggregate_answers")
    graph.add_edge("aggregate_answers", END)

    return graph.compile(
        checkpointer=checkpointer or MemorySaver(),
        interrupt_before=["request_clarification"],
    )
