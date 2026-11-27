from __future__ import annotations

import json
import logging
import re
import time

import httpx

from .config import AISettings
from .tokenizer import count_tokens, tokenize

log = logging.getLogger("ai.llm")

CHAT_FALLBACK_TEXT = (
    "你好！我是 Mind AI 知识库助手。"
    "你可以直接问文档里的内容，或先在知识库中上传、选择资料。"
)



class LLMUnavailable(RuntimeError):
    """模型暂时不可用（限流、超时、余额不足等），上层应降级而不是直接 500。"""



class ExtractiveAnswerer:
    """没有 LLM 时的抽取式兜底：只根据召回资料组织答案，不编造。"""

    def answer(
        self,
        question: str,
        evidence: list[dict],
        history_summary: str = "",
        sub_answers: list[str] | None = None,
        mode: str = "qa",
    ) -> str:
        if not evidence:
            if mode == "chat":
                return CHAT_FALLBACK_TEXT
            return "没有检索到足够相关的资料。请换一个更具体的说法，或先上传对应文档。"

        query_tokens = set(tokenize(question))
        snippets: list[tuple[int, str, str]] = []
        for item in evidence:
            content = str(item.get("content", "")).strip()
            if not content:
                continue
            score = sum(1 for t in tokenize(content) if t in query_tokens)
            snippets.append((score, str(item.get("title", "资料")), content))

        snippets.sort(key=lambda x: x[0], reverse=True)
        lines = ["根据检索到的资料："]
        for idx, (_, title, content) in enumerate(snippets[:3], start=1):
            clipped = content[:280].replace("\n", " ")
            lines.append(f"{idx}. 《{title}》{clipped}")
        lines.append("")
        lines.append("综合来看，以上资料与问题最相关的部分已列出；如需更精确的结论，可以继续追问或指定知识库。")
        return "\n".join(lines)

    def stream_answer(
        self,
        question: str,
        evidence: list[dict],
        history_summary: str = "",
        sub_answers: list[str] | None = None,
        mode: str = "qa",
    ):
        text = self.answer(question, evidence, history_summary, sub_answers, mode)
        yield from stream_text(text)


class OpenAICompatibleLLM:
    """OpenAI 兼容 /chat/completions，未配置时由上层降级为 ExtractiveAnswerer。"""

    def __init__(self, settings: AISettings) -> None:
        self.settings = settings

    @property
    def endpoint(self) -> str:
        base = (self.settings.llm_base_url or "").strip().rstrip("/")
        if base.endswith("/chat/completions"):
            return base
        return base + "/chat/completions"

    def answer(
        self,
        question: str,
        evidence: list[dict],
        history_summary: str = "",
        sub_answers: list[str] | None = None,
        mode: str = "qa",
    ) -> str:
        messages = self._build_messages(question, evidence, history_summary, sub_answers, mode)
        return self._complete(
            messages,
            temperature=0.5 if mode == "chat" and not evidence else 0.2,
            max_tokens=300 if mode == "chat" and not evidence else None,
        )

    def stream_answer(
        self,
        question: str,
        evidence: list[dict],
        history_summary: str = "",
        sub_answers: list[str] | None = None,
        mode: str = "qa",
    ):
        """逐 token 流式生成，供 SSE 直接向前端输出。"""
        messages = self._build_messages(question, evidence, history_summary, sub_answers, mode)
        yield from self._stream_complete(
            messages,
            temperature=0.5 if mode == "chat" and not evidence else 0.2,
            max_tokens=300 if mode == "chat" and not evidence else None,
        )

    def _build_messages(
        self,
        question: str,
        evidence: list[dict],
        history_summary: str = "",
        sub_answers: list[str] | None = None,
        mode: str = "qa",
    ) -> list[dict]:
        if mode == "chat" and not evidence:
            return [
                {
                    "role": "system",
                    "content": (
                        "你是 Mind AI 的知识库问答助手。用户现在是在进行普通交流，"
                        "请用中文友好、简洁、自然地回应，并顺势提示对方可以开始询问文档内容。"
                        "不要提资料为空，也不要编造知识库内容。"
                    ),
                },
                {"role": "user", "content": question},
            ]

        context_parts = []
        for item in evidence[:8]:
            context_parts.append(
                f"[{item.get('title', '资料')}] {item.get('content', '')[:1200]}"
            )
        system = (
            "你是 Mind AI 的知识库问答助手。只依据提供的资料回答；"
            "资料不足时明确说不足，不要编造。回答用中文，简洁，列出依据。"
        )
        user = (
            f"历史摘要：{history_summary[:500]}\n"
            f"问题：{question}\n"
            f"资料：\n" + "\n\n".join(context_parts)
        )
        return [
            {"role": "system", "content": system},
            {"role": "user", "content": user},
        ]

    def analyze_query(self, question: str, history_summary: str = "") -> dict | None:
        """在 rewrite_query 节点做意图判断：普通交流，还是需要检索文档。

        返回 {"intent": "chat"|"retrieval", "rewritten": str, "sub_questions": [...]}。
        模型不可用或输出不可解析时返回 None，由上层退回规则版 planner。
        """
        if not self.settings.llm_base_url or not self.settings.llm_model:
            return None
        system = (
            "你是对话路由分析器。不要用关键词硬匹配，要理解整句话的意图，"
            "判断用户当前属于下面哪一类：\n"
            "A. chat：打招呼、寒暄、感谢、告别、闲聊，或者询问“你是谁/你能做什么”这类不需要查资料的话。\n"
            "B. retrieval：需要查询知识库或文档才能回答的问题，包括概念、事实、流程、文档内容、对比、总结等。\n\n"
            "只输出一个 JSON 对象，不要解释，不要代码块，格式严格为：\n"
            '{"intent":"chat" 或 "retrieval","multi":true 或 false,'
            '"rewritten":"完整问句","sub_questions":["子问题"]}\n'
            "规则：\n"
            "- chat：rewritten 保持原话，multi=false，sub_questions 必须是空数组。\n"
            "- retrieval：rewritten 要补全指代、写成可以独立检索的问句；"
            "sub_questions 拆成最多 4 个互相独立、都能单独检索的问题。\n"
            "- multi 表示原话是否真的包含多个独立问题：只有一个问题时为 false，"
            "此时 sub_questions 只放一条，不要生成同义改写、追问、应用场景或无关扩展；"
            "只有原话确实包含多个问题时才为 true。"
        )
        messages = [
            {"role": "system", "content": system},
            {
                "role": "user",
                "content": f"历史摘要：{history_summary[:300]}\n当前用户输入：{question}",
            },
        ]
        try:
            raw = self._complete(messages, temperature=0.0, max_tokens=300)
        except Exception as exc:
            log.warning("query analyze failed: %s", exc)
            return None

        data = _parse_analysis_json(raw)
        if data is None:
            log.warning("query analyze returned invalid JSON: %s", raw[:200])
            return None
        intent = str(data.get("intent") or "").strip().lower()
        if intent not in {"chat", "retrieval"}:
            return None
        sub_questions = data.get("sub_questions")
        if not isinstance(sub_questions, list):
            sub_questions = []
        cleaned = [str(item).strip() for item in sub_questions if str(item).strip()]
        multi = data.get("multi")
        if isinstance(multi, str):
            multi = multi.strip().lower() in {"true", "1", "yes"}
        multi = bool(multi)
        return {
            "intent": intent,
            "multi": multi,
            "rewritten": str(data.get("rewritten") or question).strip() or question,
            "sub_questions": cleaned[:4],
        }

    def _complete(
        self,
        messages: list[dict],
        temperature: float = 0.2,
        max_tokens: int | None = None,
    ) -> str:
        headers = {"Content-Type": "application/json"}
        if self.settings.llm_api_key:
            headers["Authorization"] = f"Bearer {self.settings.llm_api_key}"
        payload = {
            "model": self.settings.llm_model,
            "messages": messages,
            "temperature": temperature,
        }
        if max_tokens:
            payload["max_tokens"] = max_tokens

        last_error = ""
        for attempt in range(2):
            try:
                with httpx.Client(timeout=self.settings.llm_timeout_seconds) as client:
                    response = client.post(self.endpoint, json=payload, headers=headers)
            except httpx.TimeoutException as exc:
                raise LLMUnavailable("模型响应超时") from exc
            except httpx.HTTPError as exc:
                raise LLMUnavailable(f"模型连接失败：{exc}") from exc

            if response.status_code == 200:
                try:
                    return response.json()["choices"][0]["message"]["content"].strip()
                except (KeyError, IndexError, TypeError) as exc:
                    raise LLMUnavailable("模型返回格式异常") from exc

            last_error = _error_detail(response)
            log.warning(
                "LLM request failed: status=%s model=%s detail=%s",
                response.status_code,
                self.settings.llm_model,
                last_error,
            )
            retryable = response.status_code == 429 or response.status_code >= 500
            # 1113 余额/资源包不足、1305 免费模型当前满负荷，重试通常没有意义。
            if (
                retryable
                and "1113" not in last_error
                and "1305" not in last_error
                and attempt == 0
            ):
                time.sleep(1.0)
                continue
            break
        raise LLMUnavailable(f"模型暂时不可用（HTTP {response.status_code}）：{last_error}")

    def _stream_complete(
        self,
        messages: list[dict],
        temperature: float = 0.2,
        max_tokens: int | None = None,
    ):
        headers = {"Content-Type": "application/json"}
        if self.settings.llm_api_key:
            headers["Authorization"] = f"Bearer {self.settings.llm_api_key}"
        payload = {
            "model": self.settings.llm_model,
            "messages": messages,
            "temperature": temperature,
            "stream": True,
        }
        if max_tokens:
            payload["max_tokens"] = max_tokens

        last_error = ""
        yielded = False
        partial = ""
        for attempt in range(2):
            try:
                with httpx.Client(timeout=self.settings.llm_timeout_seconds) as client:
                    with client.stream(
                        "POST", self.endpoint, json=payload, headers=headers
                    ) as response:
                        if response.status_code != 200:
                            response.read()
                            last_error = _error_detail(response)
                            log.warning(
                                "LLM stream failed: status=%s model=%s detail=%s",
                                response.status_code,
                                self.settings.llm_model,
                                last_error,
                            )
                            retryable = (
                                response.status_code == 429
                                or response.status_code >= 500
                            )
                            if (
                                retryable
                                and "1113" not in last_error
                                and "1305" not in last_error
                                and attempt == 0
                            ):
                                time.sleep(1.0)
                                continue
                            break

                        for line in response.iter_lines():
                            if not line:
                                continue
                            text = line.strip()
                            if not text.startswith("data:"):
                                continue
                            data = text[5:].strip()
                            if data == "[DONE]":
                                return
                            try:
                                event = json.loads(data)
                                choice = event["choices"][0]
                                content = (choice.get("delta") or {}).get("content")
                            except (ValueError, KeyError, IndexError, TypeError):
                                continue
                            if content:
                                yielded = True
                                partial += content
                                yield content
                        return
            except (httpx.TimeoutException, httpx.HTTPError) as exc:
                if yielded:
                    log.warning("LLM stream interrupted after partial output: %s", exc)
                    yield from self._continue_after_partial(
                        messages, partial, temperature, max_tokens
                    )
                    return
                raise LLMUnavailable(f"模型流式连接失败：{exc}") from exc

        raise LLMUnavailable(
            f"模型暂时不可用（HTTP 流式请求）：{last_error or '连接失败'}"
        )

    def _continue_after_partial(
        self,
        messages: list[dict],
        partial: str,
        temperature: float,
        max_tokens: int | None,
    ):
        """流式连接在已经输出半截后断开时，补全剩余内容而不是静默截断。"""
        if not partial or partial.rstrip().endswith(("。", "！", "？", "”", "」", "…")):
            return
        continuation_messages = list(messages) + [
            {"role": "assistant", "content": partial[-1200:]},
            {
                "role": "user",
                "content": (
                    "上一条回答在传输中断处被截断。请只输出紧接着的剩余内容，"
                    "不要重复已输出的部分，也不要重新开头。"
                ),
            },
        ]
        try:
            continuation = self._complete(
                continuation_messages,
                temperature=temperature,
                max_tokens=max_tokens,
            )
        except Exception as exc:
            log.warning("LLM continuation failed: %s", exc)
            return

        continuation = continuation.strip()
        if not continuation:
            return
        # 去掉模型为了衔接而重复的尾部，避免同一段话出现两遍。
        overlap = 0
        for size in range(min(len(partial), len(continuation), 120), 0, -1):
            if partial.endswith(continuation[:size]):
                overlap = size
                break
        if overlap < min(6, len(partial)):
            log.warning("LLM continuation did not match partial output, discarded")
            return
        rest = continuation[overlap:].lstrip()
        if rest:
            yield rest


def _parse_analysis_json(raw: str) -> dict | None:
    text = (raw or "").strip()
    if text.startswith("```"):
        text = re.sub(r"^```(?:json)?\s*", "", text)
        text = re.sub(r"\s*```$", "", text)
    match = re.search(r"\{.*\}", text, re.DOTALL)
    if not match:
        return None
    try:
        data = json.loads(match.group(0))
    except (ValueError, TypeError):
        return None
    return data if isinstance(data, dict) else None


def _error_detail(response: httpx.Response) -> str:
    try:
        body = response.json()
    except ValueError:
        return (response.text or "")[:200]
    error = body.get("error") if isinstance(body, dict) else None
    if isinstance(error, dict):
        code = str(error.get("code") or "").strip()
        message = str(error.get("message") or error)[:180]
        return f"{code} {message}".strip()
    if isinstance(body, dict):
        return str(body.get("message") or body.get("detail") or body)[:200]
    return str(body)[:200]


class ResilientAnswerer:
    """主模型失败时自动切到备用模型/抽取式回答，避免整轮对话直接 500。"""

    def __init__(self, primary, fallback) -> None:
        self.primary = primary
        self.fallback = fallback

    def answer(
        self,
        question: str,
        evidence: list[dict],
        history_summary: str = "",
        sub_answers: list[str] | None = None,
        mode: str = "qa",
    ) -> str:
        try:
            return self.primary.answer(
                question, evidence, history_summary, sub_answers, mode
            )
        except Exception as exc:
            log.warning("LLM unavailable, trying fallback answerer: %s", exc)
            return self.fallback.answer(
                question, evidence, history_summary, sub_answers, mode
            )

    def stream_answer(
        self,
        question: str,
        evidence: list[dict],
        history_summary: str = "",
        sub_answers: list[str] | None = None,
        mode: str = "qa",
    ):
        streamer = getattr(self.primary, "stream_answer", None)
        if streamer is not None:
            yielded = False
            try:
                for token in streamer(
                    question, evidence, history_summary, sub_answers, mode
                ):
                    yielded = True
                    yield token
                return
            except Exception as exc:
                log.warning("primary streaming failed: %s", exc)
                if yielded:
                    # 已经向前端输出了半截内容，不能再从备用模型从头补一遍。
                    log.warning("stream interrupted after partial output, stop here")
                    return

        fallback_streamer = getattr(self.fallback, "stream_answer", None)
        if fallback_streamer is not None:
            try:
                for token in fallback_streamer(
                    question, evidence, history_summary, sub_answers, mode
                ):
                    yield token
                return
            except Exception as exc:
                log.warning("fallback streaming failed: %s", exc)

        # 最后一层：用非流式答案按标点切块，至少保持前端“逐段出现”的体验。
        try:
            text = self.fallback.answer(
                question, evidence, history_summary, sub_answers, mode
            )
        except Exception as exc:
            log.error("all answerers failed: %s", exc)
            return
        yield from stream_text(text)

    def analyze_query(self, question: str, history_summary: str = "") -> dict | None:
        analyzer = getattr(self.primary, "analyze_query", None)
        if analyzer is not None:
            try:
                result = analyzer(question, history_summary)
            except Exception as exc:
                log.warning("primary query analyze failed: %s", exc)
            else:
                if result is not None:
                    return result
        analyzer = getattr(self.fallback, "analyze_query", None)
        if analyzer is not None:
            try:
                return analyzer(question, history_summary)
            except Exception as exc:
                log.warning("fallback query analyze failed: %s", exc)
        return None



def build_answerer(settings: AISettings):
    fallback = ExtractiveAnswerer()
    if not (settings.llm_base_url and settings.llm_model):
        return fallback

    primary = OpenAICompatibleLLM(settings)
    if settings.llm_fallback_base_url and settings.llm_fallback_model:
        fallback_settings = settings.model_copy(
            update={
                "llm_base_url": settings.llm_fallback_base_url,
                "llm_model": settings.llm_fallback_model,
                "llm_api_key": settings.llm_fallback_api_key or settings.embedding_api_key,
                "llm_timeout_seconds": settings.llm_fallback_timeout_seconds,
            }
        )
        secondary = OpenAICompatibleLLM(fallback_settings)
        return ResilientAnswerer(primary, ResilientAnswerer(secondary, fallback))
    return ResilientAnswerer(primary, fallback)


def stream_text(answer: str, chunk_size: int = 28):
    """把最终答案按标点/长度切块，供 SSE 逐段输出。"""
    if not answer:
        return
    buffer = ""
    for char in answer:
        buffer += char
        if len(buffer) >= chunk_size and char in "。！？；\n，, ":
            yield buffer
            buffer = ""
    if buffer:
        yield buffer
