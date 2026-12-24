import json
import logging
import re
import time
from types import UnionType
from typing import Any, Literal, TypeVar, Union, get_args, get_origin
from pydantic import BaseModel
from pydantic_core import PydanticUndefined

from app.core.config import get_settings
from app.core.metrics import metrics_store

logger = logging.getLogger(__name__)
T = TypeVar("T", bound=BaseModel)

_last_llm_error: str | None = None
_llm_client_cache: dict[tuple[Any, ...], Any] = {}

_WRAPPER_KEYS = ("data", "result", "output", "response", "properties")
_ENUM_ALIASES: dict[str, list[str]] = {
    "STRONG_RECOMMEND": ["STRONG_HIRE", "强烈推荐", "非常推荐", "高度匹配", "极力推荐"],
    "RECOMMEND": ["HIRE", "推荐", "建议推进", "比较推荐", "匹配"],
    "BORDERLINE": ["HOLD", "待定", "待定复核", "观望", "一般"],
    "NOT_RECOMMEND": ["NO_HIRE", "暂不推荐", "不推荐", "不匹配", "淘汰"],
    "STRONG_HIRE": ["STRONG_RECOMMEND", "强烈推荐录用", "强烈推荐", "非常推荐"],
    "HIRE": ["RECOMMEND", "建议录用", "推荐录用", "录用"],
    "HOLD": ["BORDERLINE", "待定复评", "待定", "继续评估"],
    "NO_HIRE": ["NOT_RECOMMEND", "暂不录用", "不录用", "不建议录用"],
    "JOB_SEARCH": ["职位搜索", "找工作", "岗位搜索", "SEARCH"],
    "SALARY_INQUIRY": ["薪资查询", "薪资咨询", "SALARY"],
    "COMPANY_INQUIRY": ["公司查询", "企业咨询", "COMPANY"],
    "CAREER_ADVICE": ["职业建议", "求职建议", "ADVICE"],
}


def get_last_llm_error() -> str | None:
    return _last_llm_error


def set_last_llm_error(err: str | None) -> None:
    global _last_llm_error
    _last_llm_error = err


def _extract_response_text(content: Any) -> str:
    if isinstance(content, str):
        text = content
    elif isinstance(content, list):
        parts: list[str] = []
        for item in content:
            if isinstance(item, str):
                parts.append(item)
            elif isinstance(item, dict) and isinstance(item.get("text"), str):
                parts.append(item["text"])
        text = "\n".join(parts) if parts else str(content)
    else:
        text = str(content)
    # 剥离思考模型内联输出的 <think>...</think> 及未闭合的 <think>... 推理块
    text = re.sub(r"<think>.*?</think>", "", text, flags=re.DOTALL)
    text = re.sub(r"<think>.*$", "", text, flags=re.DOTALL)
    return text.strip()


def _try_parse_json_object(candidate: str) -> dict[str, Any] | None:
    for strict in (True, False):
        try:
            obj = json.loads(candidate, strict=strict)
            if isinstance(obj, dict):
                return obj
        except json.JSONDecodeError:
            pass
    # 清理常见尾随逗号后再试一次
    cleaned = re.sub(r",\s*([}\]])", r"\1", candidate)
    try:
        obj = json.loads(cleaned, strict=False)
        if isinstance(obj, dict):
            return obj
    except json.JSONDecodeError:
        pass
    return None


def _extract_json_block(raw: str) -> dict[str, Any]:
    raw = raw.strip()
    candidates: list[dict[str, Any]] = []

    direct = _try_parse_json_object(raw)
    if direct is not None:
        return direct

    for match in re.finditer(r"```(?:json)?\s*(.*?)\s*```", raw, re.DOTALL | re.IGNORECASE):
        parsed = _try_parse_json_object(match.group(1).strip())
        if parsed is not None:
            candidates.append(parsed)

    decoder = json.JSONDecoder(strict=False)
    idx = raw.find("{")
    while idx != -1:
        try:
            obj, end_idx = decoder.raw_decode(raw, idx)
            if isinstance(obj, dict):
                candidates.append(obj)
                idx = raw.find("{", end_idx)
                continue
        except json.JSONDecodeError:
            pass
        idx = raw.find("{", idx + 1)

    if candidates:
        return max(candidates, key=lambda d: len(json.dumps(d, ensure_ascii=False)))

    # 最后尝试首尾大括号截取 + 尾逗号修复
    first = raw.find("{")
    last = raw.rfind("}")
    if first != -1 and last > first:
        parsed = _try_parse_json_object(raw[first : last + 1])
        if parsed is not None:
            return parsed

    parsed = json.loads(raw)
    if not isinstance(parsed, dict):
        raise ValueError("LLM response JSON is not an object")
    return parsed


def _unwrap_optional(annotation: Any) -> tuple[Any, bool]:
    origin = get_origin(annotation)
    if origin in (Union, UnionType):
        args = get_args(annotation)
        allows_none = type(None) in args
        non_none = [a for a in args if a is not type(None)]
        return (non_none[0] if len(non_none) == 1 else annotation), allows_none
    return annotation, False


def _parse_number(val: Any) -> float | None:
    if isinstance(val, bool):
        return None
    if isinstance(val, (int, float)):
        return float(val)
    if isinstance(val, str):
        s = val.strip()
        if not s or s.lower() in {"null", "none", "n/a", "未知", "无", "不限"}:
            return None
        m = re.search(r"-?\d+(?:\.\d+)?", s)
        if m:
            return float(m.group(0))
    return None


def _extract_numeric_bounds(field_info: Any) -> tuple[float | None, float | None]:
    ge = le = None
    for meta in getattr(field_info, "metadata", ()):
        if getattr(meta, "ge", None) is not None:
            ge = float(meta.ge)
        if getattr(meta, "le", None) is not None:
            le = float(meta.le)
    return ge, le


def _coerce_literal(val: Any, allowed: tuple[Any, ...]) -> Any:
    if val in allowed:
        return val
    if not isinstance(val, str):
        return val
    s = val.strip()
    upper = s.upper()
    for opt in allowed:
        if isinstance(opt, str) and opt.upper() == upper:
            return opt
    for opt in allowed:
        aliases = _ENUM_ALIASES.get(str(opt), [])
        # 仅匹配完整别名，避免“不推荐”命中“推荐”、NO_HIRE 命中 HIRE。
        if any(a.upper() == upper for a in aliases):
            return opt
    return val


def _normalize_payload_for_schema(payload: dict[str, Any], schema_model: type[BaseModel]) -> dict[str, Any]:
    """在 Pydantic 严格校验前，容错修复真实大模型常见轻微格式偏移（外层包装、null 列表、浮点转整、%字符串、中英文枚举等）。"""
    if not isinstance(payload, dict):
        return payload

    fields = schema_model.model_fields
    data = payload
    # 若顶层未包含任何 schema 字段，尝试剥离单层常见包装键
    if not any(k in data for k in fields):
        for wk in _WRAPPER_KEYS:
            inner = data.get(wk)
            if isinstance(inner, dict) and any(k in inner for k in fields):
                data = inner
                break

    out: dict[str, Any] = {}
    for name, field_info in fields.items():
        if name not in data:
            continue
        raw_val = data[name]
        base_type, allows_none = _unwrap_optional(field_info.annotation)
        has_default = (
            field_info.default is not PydanticUndefined
            or field_info.default_factory is not None
        )

        # 非 Optional 字段若 LLM 显式返回 null，有默认值则省略让 Pydantic 回退默认值
        if raw_val is None:
            if allows_none:
                out[name] = None
            elif has_default:
                continue
            elif base_type is str:
                out[name] = ""
            elif get_origin(base_type) is list:
                out[name] = []
            elif get_origin(base_type) is dict:
                out[name] = {}
            elif base_type is bool:
                out[name] = False
            else:
                out[name] = None
            continue

        origin = get_origin(base_type)

        # 嵌套 BaseModel
        if isinstance(base_type, type) and issubclass(base_type, BaseModel):
            if isinstance(raw_val, dict):
                if allows_none and not raw_val:
                    out[name] = None
                else:
                    out[name] = _normalize_payload_for_schema(raw_val, base_type)
            elif allows_none and raw_val in ("", [], "null", "None"):
                out[name] = None
            else:
                out[name] = raw_val
            continue

        # Literal 枚举
        if origin is Literal:
            out[name] = _coerce_literal(raw_val, get_args(base_type))
            continue

        # list[...]
        if origin is list:
            item_args = get_args(base_type)
            item_type = item_args[0] if item_args else Any
            if isinstance(raw_val, str):
                items = [seg.strip(" -•·") for seg in re.split(r"[\n;；]+", raw_val) if seg.strip(" -•·")]
                out[name] = items
            elif isinstance(raw_val, list):
                if item_type is str:
                    out[name] = [str(x).strip() for x in raw_val if x is not None and str(x).strip()]
                elif item_type is float:
                    nums = [_parse_number(x) for x in raw_val]
                    out[name] = [n for n in nums if n is not None]
                elif isinstance(item_type, type) and issubclass(item_type, BaseModel):
                    out[name] = [
                        _normalize_payload_for_schema(x, item_type) if isinstance(x, dict) else x
                        for x in raw_val
                    ]
                else:
                    out[name] = raw_val
            else:
                out[name] = [str(raw_val)] if item_type is str else []
            continue

        # dict
        if origin is dict:
            out[name] = raw_val if isinstance(raw_val, dict) else {}
            continue

        # str
        if base_type is str:
            if isinstance(raw_val, list):
                out[name] = "\n".join(str(x).strip() for x in raw_val if x is not None and str(x).strip())
            elif isinstance(raw_val, dict):
                out[name] = json.dumps(raw_val, ensure_ascii=False)
            else:
                text_val = str(raw_val).strip()
                if allows_none and text_val.lower() in {"", "null", "none"}:
                    out[name] = None
                else:
                    out[name] = text_val
            continue

        # bool
        if base_type is bool:
            if isinstance(raw_val, bool):
                out[name] = raw_val
            elif isinstance(raw_val, str):
                out[name] = raw_val.strip().lower() in {"true", "1", "yes", "是"}
            else:
                out[name] = bool(raw_val)
            continue

        # int / float
        if base_type in (int, float):
            num = _parse_number(raw_val)
            if num is None:
                if allows_none:
                    out[name] = None
                elif has_default:
                    continue
                else:
                    out[name] = raw_val
                continue
            ge, le = _extract_numeric_bounds(field_info)
            if le == 1.0 and num > 1.0 and num <= 100.0:
                num = num / 100.0
            if ge is not None:
                num = max(ge, num)
            if le is not None:
                num = min(le, num)
            out[name] = int(round(num)) if base_type is int else round(num, 4)
            continue

        out[name] = raw_val

    return out


def _get_cached_chat_client(
    api_key: str,
    base_url: str,
    model: str,
    timeout: float,
    max_tokens: int,
    extra_body: dict[str, Any] | None,
    use_json_mode: bool,
):
    from langchain_openai import ChatOpenAI

    extra_key = tuple(sorted(extra_body.items())) if extra_body else ()
    cache_key = (api_key, base_url, model, round(timeout, 1), max_tokens, extra_key, use_json_mode)
    cached = _llm_client_cache.get(cache_key)
    if cached is not None:
        return cached

    llm_kwargs: dict[str, Any] = {
        "api_key": api_key,
        "base_url": base_url,
        "model": model,
        "temperature": 0.2,
        "max_tokens": max_tokens,
        "timeout": timeout,
        "max_retries": 0,
    }
    if extra_body:
        llm_kwargs["extra_body"] = extra_body
    if use_json_mode:
        llm_kwargs["model_kwargs"] = {"response_format": {"type": "json_object"}}

    client = ChatOpenAI(**llm_kwargs)
    if len(_llm_client_cache) > 16:
        _llm_client_cache.clear()
    _llm_client_cache[cache_key] = client
    return client


async def invoke_llm_json(
    system_prompt: str,
    user_prompt: str,
    schema_model: type[T],
) -> tuple[T | None, str]:
    """
    通过 LangChain ChatOpenAI 调用 OpenAI 兼容大模型（默认阿里云百炼 deepseek-v4.1-flash-1214），
    经容错归一化后再用 Pydantic 严格校验结构化 JSON。
    返回 (validated_model_or_None, engine_used)。
    """
    global _last_llm_error
    settings = get_settings()
    if not settings.llm_available:
        return None, "fallback"

    deadline = time.monotonic() + max(5.0, float(settings.llm_timeout_seconds))
    try:
        from langchain_core.messages import HumanMessage, SystemMessage

        extra_body: dict[str, Any] | None = None
        base_lower = settings.llm_base_url.lower()
        if "dashscope" in base_lower or "aliyuncs.com" in base_lower:
            extra_body = {"enable_thinking": settings.llm_enable_thinking}

        use_json_mode = not settings.llm_enable_thinking
        schema_hint = json.dumps(schema_model.model_json_schema(), ensure_ascii=False)
        full_system = (
            f"{system_prompt}\n\n"
            "必须严格返回单个合法 JSON 对象（键名与类型严格匹配 Schema），不要输出任何解释或多余包装。"
            "JSON Schema 如下：\n"
            f"{schema_hint}"
        )
        messages = [SystemMessage(content=full_system), HumanMessage(content=user_prompt)]

        remaining = max(3.0, deadline - time.monotonic())
        llm = _get_cached_chat_client(
            settings.effective_llm_api_key,
            settings.llm_base_url,
            settings.llm_model,
            remaining,
            settings.llm_max_tokens,
            extra_body,
            use_json_mode,
        )
        try:
            response = await llm.ainvoke(messages)
        except Exception as call_exc:
            err_lower = str(call_exc).lower()
            remaining = deadline - time.monotonic()
            # 1) 若上游接口不识别 enable_thinking 或 response_format，在剩余预算内移除扩展参数重试一次
            param_unsupported = any(
                k in err_lower
                for k in (
                    "enable_thinking",
                    "extra_body",
                    "response_format",
                    "json_object",
                    "unknown",
                    "unrecognized",
                    "unsupported",
                    "not supported",
                    "invalid parameter",
                )
            )
            transient_err = any(
                k in err_lower for k in ("429", "502", "503", "504", "connection", "reset by peer", "temporarily")
            )
            if remaining >= 4.0 and (param_unsupported and (extra_body or use_json_mode)):
                llm = _get_cached_chat_client(
                    settings.effective_llm_api_key,
                    settings.llm_base_url,
                    settings.llm_model,
                    remaining,
                    settings.llm_max_tokens,
                    None,
                    False,
                )
                response = await llm.ainvoke(messages)
            elif remaining >= 5.0 and transient_err:
                llm = _get_cached_chat_client(
                    settings.effective_llm_api_key,
                    settings.llm_base_url,
                    settings.llm_model,
                    remaining,
                    settings.llm_max_tokens,
                    extra_body,
                    use_json_mode,
                )
                response = await llm.ainvoke(messages)
            else:
                raise

        finish_reason = (getattr(response, "response_metadata", None) or {}).get("finish_reason")
        content = _extract_response_text(response.content)
        if not content:
            raise ValueError(f"Empty LLM response content (finish_reason={finish_reason})")
        raw_payload = _extract_json_block(content)
        normalized_payload = _normalize_payload_for_schema(raw_payload, schema_model)
        validated = schema_model.model_validate(normalized_payload)
        _last_llm_error = None
        return validated, "llm"
    except Exception as exc:
        _last_llm_error = type(exc).__name__ + (f" (HTTP {exc.status_code})" if getattr(exc, "status_code", None) else "")
        metrics_store.record_error()
        logger.warning("LLM call degraded to fallback (%s): %s", settings.llm_model, _last_llm_error)
        return None, "fallback"
