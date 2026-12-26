from functools import lru_cache
from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict

SERVICE_DIR = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=(SERVICE_DIR.parent / ".env", SERVICE_DIR / ".env"),
        env_file_encoding="utf-8",
        env_ignore_empty=True,
        extra="ignore",
    )

    app_name: str = "jobmeet-ai-service"
    app_version: str = "1.0.0"
    host: str = "0.0.0.0"
    port: int = 8200

    # LLM & Embedding (OpenAI-compatible，自动兼容阿里云百炼 DASHSCOPE_API_KEY)
    llm_api_key: str = ""
    dashscope_api_key: str = ""
    llm_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    llm_model: str = "deepseek-v4.1-flash-1214"
    llm_enable_thinking: bool = False
    llm_max_tokens: int = 2048
    embedding_api_key: str = ""
    embedding_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    embedding_model: str = "text-embedding-v3"
    embedding_dimensions: int = 64
    embedding_batch_size: int = 10
    llm_timeout_seconds: float = Field(default=25.0, gt=0)
    ai_force_fallback: bool = False

    # Middleware
    redis_host: str = "127.0.0.1"
    redis_port: int = 6379
    redis_password: str = ""
    mongo_uri: str = ""
    elasticsearch_url: str = "http://127.0.0.1:9200"
    es_job_index: str = "jobmeet_jobs"
    kafka_bootstrap_servers: str = "127.0.0.1:9092"
    kafka_enabled: bool = False

    # Java callbacks
    internal_callback_token: str = ""
    application_service_url: str = "http://127.0.0.1:8105"
    interview_service_url: str = "http://127.0.0.1:8106"

    @property
    def effective_llm_api_key(self) -> str:
        return self.llm_api_key.strip() or self.dashscope_api_key.strip()

    @property
    def effective_embedding_api_key(self) -> str:
        return self.embedding_api_key.strip() or self.effective_llm_api_key

    @property
    def llm_available(self) -> bool:
        return bool(self.effective_llm_api_key) and not self.ai_force_fallback

    @property
    def embedding_available(self) -> bool:
        return bool(self.effective_embedding_api_key) and not self.ai_force_fallback


@lru_cache
def get_settings() -> Settings:
    return Settings()
