from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """全局配置，全部可用环境变量覆盖（也支持 mind-python/.env）。"""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
        case_sensitive=False,
    )

    # ---- RabbitMQ（与 Java 约定一致） ----
    rabbitmq_url: str = "amqp://guest:guest@127.0.0.1:5672/"
    parse_queue: str = "queue.doc.parse.py"
    parse_prefetch: int = 2
    parse_max_retry: int = 3

    # ---- Java 内部接口鉴权：必须与 mind.parse.callback-token 一致 ----
    parse_token: str = "mind-parse-token-dev"

    # ---- 下载/回调超时与上传体积上限（Java 侧同样是 50MB） ----
    http_timeout_seconds: float = 90.0
    parse_task_timeout_seconds: float = 600.0
    max_file_bytes: int = 50 * 1024 * 1024
    max_content_chars: int = 8_000_000

    # ---- 解析能力开关 ----
    enable_ocr: bool = False  # 扫描件 OCR，需要额外安装 requirements-ocr.txt

    # ---- 两个服务的健康检查端口 ----
    parse_health_port: int = 8090
    ai_health_port: int = 8091
    bind_host: str = "0.0.0.0"

    log_level: str = "INFO"


@lru_cache
def get_settings() -> Settings:
    return Settings()
