from __future__ import annotations

from dataclasses import dataclass, field

from .tokenizer import count_tokens, split_sentences, tokenize


@dataclass
class ChildChunk:
    id: str
    parent_id: str
    doc_id: str
    title: str
    content: str
    token_count: int
    knowledge_id: str
    ordinal: int = 0
    vector: list[float] = field(default_factory=list)


@dataclass
class ParentChunk:
    id: str
    doc_id: str
    title: str
    content: str
    token_count: int
    knowledge_id: str
    ordinal: int = 0
    child_ids: list[str] = field(default_factory=list)
    children: list[ChildChunk] = field(default_factory=list)


@dataclass
class ChunkBundle:
    doc_id: str
    parents: list[ParentChunk]
    children: list[ChildChunk]

    @property
    def parent_count(self) -> int:
        return len(self.parents)

    @property
    def child_count(self) -> int:
        return len(self.children)


class ParentChildChunker:
    """父子切片：先在 2000-4000 token 建父片，再只在父片内部切 500-800 token 子片。"""

    def __init__(
        self,
        parent_min_tokens: int = 2000,
        parent_max_tokens: int = 4000,
        child_min_tokens: int = 500,
        child_max_tokens: int = 800,
    ) -> None:
        if parent_min_tokens <= 0 or parent_max_tokens < parent_min_tokens:
            raise ValueError("parent token range invalid")
        if child_min_tokens <= 0 or child_max_tokens < child_min_tokens:
            raise ValueError("child token range invalid")
        self.parent_min_tokens = parent_min_tokens
        self.parent_max_tokens = parent_max_tokens
        self.child_min_tokens = child_min_tokens
        self.child_max_tokens = child_max_tokens

    def split(self, doc_id: str | int, title: str, content: str, knowledge_id: str | int) -> ChunkBundle:
        doc_key = str(doc_id)
        kb_key = str(knowledge_id)
        parent_texts = self._split_parents(content)
        parents: list[ParentChunk] = []
        children: list[ChildChunk] = []

        for p_idx, parent_text in enumerate(parent_texts):
            parent_id = f"{doc_key}_p{p_idx:04d}"
            parent = ParentChunk(
                id=parent_id,
                doc_id=doc_key,
                title=title or "",
                content=parent_text,
                token_count=count_tokens(parent_text),
                knowledge_id=kb_key,
                ordinal=p_idx,
            )
            child_texts = self._split_children(parent_text)
            for c_idx, child_text in enumerate(child_texts):
                child_id = f"{parent_id}_c{c_idx:02d}"
                child = ChildChunk(
                    id=child_id,
                    parent_id=parent_id,
                    doc_id=doc_key,
                    title=title or "",
                    content=child_text,
                    token_count=count_tokens(child_text),
                    knowledge_id=kb_key,
                    ordinal=c_idx,
                )
                parent.child_ids.append(child_id)
                parent.children.append(child)
                children.append(child)
            parents.append(parent)

        return ChunkBundle(doc_id=doc_key, parents=parents, children=children)

    def _split_parents(self, content: str) -> list[str]:
        sentences = split_sentences(content)
        if not sentences:
            return []

        pieces: list[str] = []
        for sentence in sentences:
            # 单个句子超过父片上限时按 token 硬切，保证不产生超长父片。
            while count_tokens(sentence) > self.parent_max_tokens:
                head, sentence = self._cut_text(sentence, self.parent_max_tokens)
                if head:
                    pieces.append(head)
            if sentence:
                pieces.append(sentence)

        parents: list[str] = []
        buffer: list[str] = []
        buffer_tokens = 0
        for piece in pieces:
            piece_tokens = count_tokens(piece)
            if buffer and buffer_tokens + piece_tokens > self.parent_max_tokens:
                parents.append("".join(buffer).strip())
                buffer, buffer_tokens = [], 0
            buffer.append(piece)
            buffer_tokens += piece_tokens
        if buffer:
            parents.append("".join(buffer).strip())
        parents = [p for p in parents if p]

        # 末尾父片过短时并入前一个父片；只有并后仍不超过上限才合并。
        if (
            len(parents) >= 2
            and count_tokens(parents[-1]) < self.parent_min_tokens
        ):
            merged = parents[-2] + parents[-1]
            if count_tokens(merged) <= self.parent_max_tokens:
                parents[-2:] = [merged]
        return parents

    def _split_children(self, parent_text: str) -> list[str]:
        if count_tokens(parent_text) <= self.child_max_tokens:
            return [parent_text]

        sentences = split_sentences(parent_text)
        if not sentences:
            return [parent_text]

        children: list[str] = []
        buffer: list[str] = []
        buffer_tokens = 0

        def flush() -> None:
            nonlocal buffer, buffer_tokens
            text = "".join(buffer).strip()
            if text:
                children.append(text)
            buffer, buffer_tokens = [], 0

        for sentence in sentences:
            while count_tokens(sentence) > self.child_max_tokens:
                head, sentence = self._cut_text(sentence, self.child_max_tokens)
                if head:
                    children.append(head)
            sentence_tokens = count_tokens(sentence)
            if buffer and buffer_tokens + sentence_tokens > self.child_max_tokens:
                flush()
            buffer.append(sentence)
            buffer_tokens += sentence_tokens

        if buffer:
            flush()

        # 末尾过短时尝试并入前一个子片；并后仍不超上限才合并。
        if len(children) >= 2 and count_tokens(children[-1]) < self.child_min_tokens:
            merged = children[-2] + children[-1]
            if count_tokens(merged) <= self.child_max_tokens:
                children[-2:] = [merged]

        return children

    def _cut_text(self, text: str, max_tokens: int) -> tuple[str, str]:
        """按 token 预算切一段，优先在标点处收尾。返回 (head, tail)。"""
        tokens = tokenize(text)
        if len(tokens) <= max_tokens:
            return text, ""
        head_tokens = tokens[:max_tokens]
        head = "".join(head_tokens)
        # 用原文字符位置尽量保留空白；找不到时退回 token 拼接结果。
        cut_at = text.find(head)
        if cut_at >= 0:
            cut_at += len(head)
            return text[:cut_at], text[cut_at:]
        return head, text[len(head):]
