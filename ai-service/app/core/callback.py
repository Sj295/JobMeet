import asyncio
import logging
from typing import Any
from urllib.parse import unquote, urlparse
import httpx

from app.core.config import get_settings

logger = logging.getLogger(__name__)


def _is_trusted_callback_url(url: str) -> bool:
    """校验回调 URL 白名单，防止 SSRF、路径穿越与内部回调凭证 X-Internal-Token 泄露。"""
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        return False
    if parsed.username is not None or parsed.password is not None:
        return False
    decoded_path = unquote(parsed.path or "")
    if not parsed.path.startswith("/internal/") or ".." in decoded_path or "\\" in decoded_path:
        return False

    settings = get_settings()
    allowed_origins = set()
    for base in (settings.application_service_url, settings.interview_service_url):
        bp = urlparse(base)
        if bp.scheme and bp.hostname:
            port = bp.port or (443 if bp.scheme == "https" else 80)
            allowed_origins.add((bp.scheme, bp.hostname.lower(), port))

    req_port = parsed.port or (443 if parsed.scheme == "https" else 80)
    return (parsed.scheme, parsed.hostname.lower(), req_port) in allowed_origins


async def post_internal_callback(url: str, payload: dict[str, Any], retries: int = 3) -> bool:
    """带指数退避重试、目标白名单校验和内部鉴权头的 Java 异步评分回调客户端。"""
    if not _is_trusted_callback_url(url):
        logger.warning("Blocked untrusted callback URL: %s", url)
        return False

    settings = get_settings()
    headers = {
        "Content-Type": "application/json",
        "X-Internal-Token": settings.internal_callback_token,
    }
    async with httpx.AsyncClient(timeout=5.0, follow_redirects=False, trust_env=False) as client:
        for attempt in range(1, retries + 1):
            try:
                resp = await client.post(url, json=payload, headers=headers)
                if 200 <= resp.status_code < 300:
                    return True
                logger.warning("Callback %s returned status %s (attempt %d)", url, resp.status_code, attempt)
                if 400 <= resp.status_code < 500 and resp.status_code != 429:
                    return False
            except Exception as exc:
                logger.warning("Callback %s failed on attempt %d: %s", url, attempt, exc)
            if attempt < retries:
                await asyncio.sleep(0.4 * (2 ** (attempt - 1)))
    return False
