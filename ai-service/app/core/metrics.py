from collections import defaultdict
from dataclasses import dataclass, field
from threading import Lock
import time


@dataclass
class AgentMetricsStore:
    total_calls: int = 0
    llm_calls: int = 0
    fallback_calls: int = 0
    error_calls: int = 0
    last_response_model: str | None = None
    input_tokens: int = 0
    output_tokens: int = 0
    embedding_calls: int = 0
    embedding_fallbacks: int = 0
    embedding_errors: int = 0
    per_agent_calls: dict[str, int] = field(default_factory=lambda: defaultdict(int))
    per_agent_fallbacks: dict[str, int] = field(default_factory=lambda: defaultdict(int))
    per_agent_total_latency_ms: dict[str, float] = field(default_factory=lambda: defaultdict(float))
    started_at: float = field(default_factory=time.time)
    _lock: Lock = field(default_factory=Lock, repr=False)

    def record(self, agent_name: str, engine: str, latency_ms: float, error: bool = False) -> None:
        with self._lock:
            self.total_calls += 1
            self.per_agent_calls[agent_name] += 1
            self.per_agent_total_latency_ms[agent_name] += float(latency_ms)
            if engine == "llm":
                self.llm_calls += 1
            else:
                self.fallback_calls += 1
                self.per_agent_fallbacks[agent_name] += 1
            if error:
                self.error_calls += 1

    def record_error(self) -> None:
        with self._lock:
            self.error_calls += 1

    def record_model_response(self, model: str | None, usage: dict) -> None:
        """只保留服务商返回的模型名和用量。格式校验失败的响应也可能产生用量。"""
        with self._lock:
            self.last_response_model = model
            self.input_tokens += usage.get("input_tokens") or 0
            self.output_tokens += usage.get("output_tokens") or 0

    def record_embedding(self, engine: str, error: bool = False) -> None:
        with self._lock:
            self.embedding_calls += 1
            if engine != "llm":
                self.embedding_fallbacks += 1
            if error:
                self.embedding_errors += 1

    def snapshot(self) -> dict:
        with self._lock:
            return {
                "uptimeSeconds": round(time.time() - self.started_at, 1),
                "totalCalls": self.total_calls,
                "llmCalls": self.llm_calls,
                "fallbackCalls": self.fallback_calls,
                "errorCalls": self.error_calls,
                "lastResponseModel": self.last_response_model,
                "inputTokens": self.input_tokens,
                "outputTokens": self.output_tokens,
                "embeddingCalls": self.embedding_calls,
                "embeddingFallbacks": self.embedding_fallbacks,
                "embeddingErrors": self.embedding_errors,
                "fallbackRate": round(
                    self.fallback_calls / self.total_calls, 4
                ) if self.total_calls else 0.0,
                "agents": {
                    name: {
                        "calls": self.per_agent_calls[name],
                        "fallbacks": self.per_agent_fallbacks[name],
                        "avgLatencyMs": round(
                            self.per_agent_total_latency_ms[name] / self.per_agent_calls[name], 2
                        ) if self.per_agent_calls[name] else 0.0,
                    }
                    for name in sorted(self.per_agent_calls)
                },
            }


metrics_store = AgentMetricsStore()
