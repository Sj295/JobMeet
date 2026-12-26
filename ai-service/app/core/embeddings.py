import asyncio
import hashlib
import logging
import math
import re
import httpx

from app.core.config import get_settings
from app.core.metrics import metrics_store

logger = logging.getLogger(__name__)

TOKEN_PATTERN = re.compile(r"[a-zA-Z0-9\+\#\.]+|[\u4e00-\u9fff]{1,2}")
_last_embedding_error: str | None = None


def get_last_embedding_error() -> str | None:
    return _last_embedding_error


def local_hashed_embedding(text: str, dim: int = 64) -> list[float]:
    """确定性中文+英文混合特征哈希向量，用于无外部 Embedding Key 时的语义相似度兜底。"""
    vec = [0.0] * dim
    normalized = text.lower().strip()
    if not normalized:
        return vec

    tokens = TOKEN_PATTERN.findall(normalized)
    # 补充中文双字切分以增强语义召回
    chinese_chars = re.findall(r"[\u4e00-\u9fff]", normalized)
    bigrams = [
        chinese_chars[i] + chinese_chars[i + 1]
        for i in range(len(chinese_chars) - 1)
    ]
    all_tokens = tokens + bigrams
    if not all_tokens:
        return vec

    for tok in all_tokens:
        digest = hashlib.sha256(tok.encode("utf-8")).digest()
        idx = int.from_bytes(digest[:4], "big") % dim
        sign = 1.0 if digest[4] % 2 == 0 else -1.0
        vec[idx] += sign

    norm = math.sqrt(sum(v * v for v in vec)) or 1.0
    return [round(v / norm, 6) for v in vec]


def cosine_similarity(v1: list[float], v2: list[float], *, neural: bool = False) -> float:
    if not v1 or not v2 or len(v1) != len(v2):
        return 0.0
    dot = sum(a * b for a, b in zip(v1, v2))
    n1 = math.sqrt(sum(a * a for a in v1))
    n2 = math.sqrt(sum(b * b for b in v2))
    if n1 == 0.0 or n2 == 0.0:
        return 0.0
    raw_cos = dot / (n1 * n2)
    if neural:
        return round(max(0.0, min(1.0, raw_cos)), 4)
    return round(max(0.0, min(1.0, (raw_cos + 1.0) / 2.0)), 4)


async def embed_texts(texts: list[str], dim: int | None = None) -> tuple[list[list[float]], str]:
    """批量调用 OpenAI 兼容 Embedding API（自动分片 <=10 且过滤空文本），失败或未配置时统一降级到本地确定性向量。"""
    global _last_embedding_error
    settings = get_settings()
    target_dim = dim if dim is not None else settings.embedding_dimensions
    if not texts:
        return [], "fallback"

    if settings.embedding_available:
        cleaned = [t.strip()[:4000] for t in texts]
        non_empty_indices = [i for i, t in enumerate(cleaned) if t]
        if not non_empty_indices:
            metrics_store.record_embedding("fallback")
            return [local_hashed_embedding(t, dim=target_dim) for t in texts], "fallback"

        batch_size = max(1, min(10, settings.embedding_batch_size))
        timeout_sec = min(12.0, settings.llm_timeout_seconds)
        headers = {"Authorization": f"Bearer {settings.effective_embedding_api_key}"}
        url = f"{settings.embedding_base_url.rstrip('/')}/embeddings"

        try:
            api_vectors: dict[int, list[float]] = {}
            async with asyncio.timeout(timeout_sec), httpx.AsyncClient(timeout=timeout_sec) as client:
                for start in range(0, len(non_empty_indices), batch_size):
                    idx_slice = non_empty_indices[start : start + batch_size]
                    batch_inputs = [cleaned[i] for i in idx_slice]
                    payload: dict[str, object] = {
                        "model": settings.embedding_model,
                        "input": batch_inputs,
                        "dimensions": target_dim,
                    }
                    resp = await client.post(url, headers=headers, json=payload)
                    if resp.status_code == 400 and "dimensions" in resp.text.lower():
                        payload.pop("dimensions", None)
                        resp = await client.post(url, headers=headers, json=payload)
                    resp.raise_for_status()
                    data = resp.json()
                    items = sorted(data["data"], key=lambda x: x["index"])
                    if [item["index"] for item in items] != list(range(len(idx_slice))):
                        raise ValueError("Invalid embedding indices")
                    for orig_idx, item in zip(idx_slice, items):
                        vector = item["embedding"]
                        if not vector or not all(math.isfinite(x) for x in vector):
                            raise ValueError("Invalid embedding values")
                        api_vectors[orig_idx] = vector

            # 确认实际维度，空白文本填充等维零向量以保证同一批维度一致
            actual_dim = len(next(iter(api_vectors.values())))
            if any(len(v) != actual_dim for v in api_vectors.values()):
                raise ValueError("Inconsistent embedding dimensions")
            result = [api_vectors.get(i, [0.0] * actual_dim) for i in range(len(texts))]
            _last_embedding_error = None
            metrics_store.record_embedding("llm")
            return result, "llm"
        except Exception as exc:
            _last_embedding_error = type(exc).__name__ + (f" (HTTP {exc.response.status_code})" if isinstance(exc, httpx.HTTPStatusError) else "")
            metrics_store.record_embedding("fallback", error=True)
            logger.warning("Embedding call degraded to fallback (%s): %s", settings.embedding_model, _last_embedding_error)

    else:
        metrics_store.record_embedding("fallback")
    return [local_hashed_embedding(t, dim=target_dim) for t in texts], "fallback"


async def embed_text(text: str, dim: int | None = None) -> tuple[list[float], str]:
    """优先调用 OpenAI 兼容 Embedding API，失败或未配置时降级到本地确定性向量。"""
    vecs, engine = await embed_texts([text], dim=dim)
    return vecs[0], engine
