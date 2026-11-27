from __future__ import annotations

import re
from dataclasses import dataclass, field

from .tokenizer import normalize


@dataclass
class QueryPlan:
    rewritten: str
    sub_questions: list[str] = field(default_factory=list)
    needs_clarification: bool = False
    clarification: str = ""


_PRONOUNS = ("这个", "那个", "它", "这里", "那里", "上述", "该", "这件事", "这东西")


class QueryPlanner:
    """规则版查询改写/拆问；后续可替换成 LLM planner，接口保持不变。"""

    def __init__(self, max_sub_questions: int = 4) -> None:
        self.max_sub_questions = max_sub_questions

    def plan(self, question: str, history_summary: str = "") -> QueryPlan:
        question = (question or "").strip()
        if not question:
            return QueryPlan(
                rewritten="",
                needs_clarification=True,
                clarification="请补充你想问的具体问题。",
            )

        # 只有指代词、且没有历史上下文时，先澄清。
        if history_summary.strip() == "" and any(question.startswith(p) for p in _PRONOUNS):
            if len(question) <= 12:
                return QueryPlan(
                    rewritten=question,
                    needs_clarification=True,
                    clarification="你指的是哪份文档、哪个功能或哪段内容？请补充对象。",
                )

        # 先按句末/分号切，再按并列连词切；保留原问题的语义顺序。
        pieces = re.split(r"[？?；;。]+", question)
        pieces = [re.sub(r"^(以及|并且|同时|还有|另外)", "", p).strip() for p in pieces]
        pieces = [p for p in pieces if p]
        if len(pieces) <= 1:
            pieces = [
                p.strip()
                for p in re.split(r"(?:以及|并且|同时|还有|另外|、)", question)
                if p.strip()
            ]
        if len(pieces) <= 1:
            pieces = [question]

        deduped: list[str] = []
        seen: set[str] = set()
        for piece in pieces:
            key = normalize(piece)
            if key in seen:
                continue
            seen.add(key)
            deduped.append(piece)

        deduped = deduped[: self.max_sub_questions]
        return QueryPlan(rewritten=question, sub_questions=deduped)
