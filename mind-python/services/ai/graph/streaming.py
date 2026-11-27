from __future__ import annotations

import logging

from langgraph.config import get_stream_writer

log = logging.getLogger("ai.graph.streaming")


def stream_answer_tokens(
    answerer,
    question: str,
    evidence: list[dict],
    history_summary: str = "",
    sub_answers: list[str] | None = None,
    mode: str = "qa",
) -> str:
    """调用 answerer 的流式接口，把 token 写进 LangGraph custom stream，并返回完整答案。"""
    try:
        writer = get_stream_writer()
    except Exception:
        writer = None

    streamer = getattr(answerer, "stream_answer", None)
    if streamer is None:
        text = answerer.answer(question, evidence, history_summary, sub_answers, mode)
        if writer is not None and text:
            writer({"type": "token", "text": text})
        return text

    chunks: list[str] = []
    for token in streamer(question, evidence, history_summary, sub_answers, mode):
        if not token:
            continue
        chunks.append(token)
        if writer is not None:
            writer({"type": "token", "text": token})
    return "".join(chunks)
