from __future__ import annotations

from typing import Annotated, TypedDict

RESET_EVIDENCE = "__reset_evidence__"
RESET_KEYS = "__reset_keys__"
RESET_ANSWERS = "__reset_answers__"


def merge_evidence(existing: list[dict], incoming: list[dict]) -> list[dict]:
    """按 parent_id 去重；同一父片保留分数更高的那条。

    incoming 带 RESET_EVIDENCE 时表示新一轮开始，先丢弃上一轮证据，
    避免同一个 thread_id 第二轮把上一轮召回混进当前答案。
    """
    base = [] if any(item.get("__reset__") == RESET_EVIDENCE for item in (incoming or [])) else (existing or [])
    merged: dict[str, dict] = {}
    for item in base:
        key = str(item.get("parent_id") or item.get("doc_id") or "")
        if key:
            merged[key] = item
    for item in incoming or []:
        if item.get("__reset__") == RESET_EVIDENCE:
            continue
        key = str(item.get("parent_id") or item.get("doc_id") or "")
        if not key:
            continue
        current = merged.get(key)
        if current is None or float(item.get("score") or 0) >= float(current.get("score") or 0):
            merged[key] = item
    return list(merged.values())


def merge_keys(existing: list[str], incoming: list[str]) -> list[str]:
    base = [] if RESET_KEYS in (incoming or []) else (existing or [])
    seen: set[str] = set()
    merged: list[str] = []
    for key in base + (incoming or []):
        if not key or key == RESET_KEYS or key in seen:
            continue
        seen.add(key)
        merged.append(key)
    return merged


def merge_answers(existing: list[str], incoming: list[str]) -> list[str]:
    base = [] if RESET_ANSWERS in (incoming or []) else (existing or [])
    merged = list(base)
    for answer in incoming or []:
        if answer and answer != RESET_ANSWERS:
            merged.append(answer)
    return merged


def merge_agent_answers(existing: list[dict], incoming: list[dict]) -> list[dict]:
    reset = any(
        isinstance(item, dict) and item.get("__reset__") == RESET_ANSWERS
        for item in (incoming or [])
    )
    base = [] if reset else (existing or [])
    merged: dict[int, dict] = {}
    for item in base:
        if isinstance(item, dict) and item.get("__reset__") != RESET_ANSWERS:
            merged[int(item.get("index") or 0)] = item
    for item in incoming or []:
        if isinstance(item, dict) and item.get("__reset__") != RESET_ANSWERS:
            merged[int(item.get("index") or 0)] = item
    return [merged[index] for index in sorted(merged)]


class ResearchState(TypedDict, total=False):
    question: str
    question_index: int
    knowledge_id: str | None
    history_summary: str
    retrieval_keys: Annotated[list[str], merge_keys]
    evidence: Annotated[list[dict], merge_evidence]
    iterations: int
    enough: bool
    compressed: str
    answer: str
    stream_answer: bool


class AgentState(TypedDict, total=False):
    question: str
    knowledge_id: str | None
    history_summary: str
    intent: str
    rewritten: str
    sub_questions: list[str]
    needs_clarification: bool
    clarification: str
    retrieval_keys: Annotated[list[str], merge_keys]
    evidence: Annotated[list[dict], merge_evidence]
    sub_answers: Annotated[list[str], merge_answers]
    agent_answers: Annotated[list[dict], merge_agent_answers]
    answer: str
    budget: dict
