from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class AISettings(BaseSettings):
    """AI/RAG 服务配置。所有项均可用环境变量覆盖。"""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
        case_sensitive=False,
    )

    # ---- 服务 ----
    bind_host: str = "0.0.0.0"
    ai_health_port: int = 8091
    log_level: str = "INFO"

    # ---- 检索 ----
    es_url: str = "http://127.0.0.1:19200"
    es_index: str = "mind_agent_chunks"
    es_enabled: bool = True
    es_timeout_seconds: float = 1.5

    milvus_uri: str = "http://127.0.0.1:19530"
    milvus_collection: str = "mind_agent_children"
    milvus_enabled: bool = False
    milvus_timeout_seconds: float = 2.0

    embedding_dim: int = 1024
    embedding_base_url: str = ""
    embedding_model: str = ""
    embedding_api_key: str = ""
    embedding_max_tokens: int = 480
    embedding_batch_size: int = 2

    parent_min_tokens: int = 2000
    parent_max_tokens: int = 4000
    child_min_tokens: int = 500
    child_max_tokens: int = 800
    retrieval_top_k: int = 5
    retrieval_candidate_k: int = 20
    lexical_weight: float = 0.45
    vector_weight: float = 0.55
    evidence_token_budget: int = 2200

    # ---- Agent 预算 ----
    max_tool_calls: int = 8
    max_iterations: int = 10
    recursion_limit: int = 50
    max_sub_questions: int = 4

    # ---- 数据库（会话历史 + LangGraph checkpoint） ----
    postgres_enabled: bool = False
    postgres_dsn: str = ""
    postgres_pool_min: int = 1
    postgres_pool_max: int = 5

    # ---- LLM（OpenAI 兼容接口；不配则使用抽取式兜底） ----
    llm_base_url: str = ""
    llm_model: str = ""
    llm_api_key: str = ""
    llm_timeout_seconds: float = 45.0

    # 主模型限流/欠费时自动尝试备用 OpenAI 兼容接口；留空则不启用。
    llm_fallback_base_url: str = ""
    llm_fallback_model: str = ""
    llm_fallback_api_key: str = ""
    llm_fallback_timeout_seconds: float = 30.0
