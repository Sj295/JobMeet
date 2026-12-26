"""智能体 2：意图识别与语义搜索 Agent (Redis 词典 + LangGraph 意图分类 + 向量生成)."""

import time
from typing import Literal, TypedDict
from langgraph.graph import END, START, StateGraph
from pydantic import BaseModel, Field

from app.core.embeddings import embed_text
from app.core.llm_factory import invoke_llm_json
from app.core.metrics import metrics_store
from app.core.redis_dict import dict_service
from app.fallback.engine import fallback_parse_intent
from app.schemas.contracts import IntentSearchRequest, IntentSearchResponse, ParsedIntent

CITY_PLACEHOLDERS = {"不限", "全国", "任意", "无", "全部", "null", "none", "any", "all"}


class _IntentLLMOutput(BaseModel):
    intentType: Literal["JOB_SEARCH", "SALARY_INQUIRY", "COMPANY_INQUIRY", "CAREER_ADVICE"] = "JOB_SEARCH"
    normalizedQuery: str = Field(min_length=1)
    city: str | None = None
    roles: list[str] = Field(default_factory=list)
    skills: list[str] = Field(default_factory=list)
    salaryMin: int | None = None
    salaryMax: int | None = None
    experienceYears: str | None = None


class IntentUpdate(TypedDict, total=False):
    dict_hits: dict[str, list[str]]
    parsed: ParsedIntent
    engine: str
    trace_nodes: list[str]


class IntentState(IntentUpdate):
    request: IntentSearchRequest


def _dedup_ci(items: list[str]) -> list[str]:
    seen: set[str] = set()
    out: list[str] = []
    for item in items:
        s = item.strip()
        if not s:
            continue
        low = s.lower()
        if low not in seen:
            seen.add(low)
            out.append(s)
    return out


async def redis_dict_node(state: IntentState) -> IntentUpdate:
    hits = dict_service.match_terms(state["request"].query)
    return {
        "dict_hits": hits,
        "trace_nodes": [*state.get("trace_nodes", []), "redis_dict_normalize"],
    }


async def intent_classify_node(state: IntentState) -> IntentUpdate:
    req = state["request"]
    hits = state.get("dict_hits", {})
    prompt = (
        f"用户原始搜索语：{req.query}\n"
        f"Redis 行业词典预匹配结果：{hits}\n"
        f"候选人已有技能：{req.candidateSkills}\n"
        "规范约束：\n"
        "1. city 仅输出城市简称（如 '北京'、'上海'、'南京'），不要带'市'字，未指定或为'全国'/'不限'时返回 null；\n"
        "2. salaryMin/salaryMax 单位统一为月薪千元(K)整数（如 25k以上 -> salaryMin=25, salaryMax=null；20k以下 -> salaryMin=null, salaryMax=20）；\n"
        "3. skills 优先复用 Redis 词典中的标准英文/中文短词。"
    )
    llm_parsed, engine = await invoke_llm_json(
        system_prompt="你是招聘意图搜索专家，请识别求职意图并严格按字段规范抽取出城市、目标岗位、技能列表、薪资下限/上限(K)及工作年限。",
        user_prompt=prompt,
        schema_model=_IntentLLMOutput,
    )
    if llm_parsed is None:
        parsed = fallback_parse_intent(req.query, req.candidateSkills)
    else:
        city = llm_parsed.city.strip() if llm_parsed.city else None
        if city and city.lower() in CITY_PLACEHOLDERS:
            city = None
        if city and city.endswith("市") and len(city) > 2:
            city = city[:-1]
        if city:
            city_canon = dict_service.match_terms(city).get("CITY", [])
            if city_canon:
                city = city_canon[0]
        if not city and hits.get("CITY"):
            city = hits["CITY"][0]

        def _norm_salary(val: int | None) -> int | None:
            if val is None or val <= 0:
                return None
            return max(1, round(val / 1000)) if val >= 1000 else val

        s_min = _norm_salary(llm_parsed.salaryMin)
        s_max = _norm_salary(llm_parsed.salaryMax)
        if s_min is not None and s_max is not None and s_max < s_min:
            s_min, s_max = s_max, s_min

        merged_skills = _dedup_ci([*hits.get("SKILL", []), *llm_parsed.skills])
        merged_roles = _dedup_ci([*llm_parsed.roles, *hits.get("ROLE", [])])
        norm_query = (llm_parsed.normalizedQuery or "").strip()
        if not norm_query:
            parts = [p for p in [city, *merged_roles, *merged_skills] if p]
            norm_query = " ".join(parts) if parts else req.query.strip()

        parsed = ParsedIntent(
            intentType=llm_parsed.intentType,
            normalizedQuery=norm_query,
            city=city,
            roles=merged_roles,
            skills=merged_skills,
            salaryMin=s_min,
            salaryMax=s_max,
            experienceYears=llm_parsed.experienceYears,
        )
    if parsed.city:
        parsed.queryWithoutCity = dict_service.without_city(req.query, parsed.city)
    return {
        "parsed": parsed,
        "engine": engine,
        "trace_nodes": [*state.get("trace_nodes", []), f"intent_classify:{engine}"],
    }


async def vectorize_node(state: IntentState) -> IntentUpdate:
    if "parsed" not in state:
        raise RuntimeError("向量化前缺少搜索意图")
    parsed = state["parsed"]
    vec, vec_engine = await embed_text(f"{state['request'].query} {parsed.normalizedQuery}")
    # 基于归一化字段重建 esFilterHint，避免保留未归一化或过期字段
    es_filter: dict[str, object] = {}
    if parsed.city:
        es_filter["city"] = parsed.city
    if parsed.salaryMin is not None:
        es_filter["salaryMinGte"] = parsed.salaryMin
    if parsed.salaryMax is not None:
        es_filter["salaryMaxLte"] = parsed.salaryMax
    if parsed.skills:
        es_filter["skills"] = parsed.skills
    updated = parsed.model_copy(update={"queryVector": vec, "esFilterHint": es_filter})
    return {
        "parsed": updated,
        "trace_nodes": [*state.get("trace_nodes", []), f"vectorize:{vec_engine}"],
    }


def _build_graph():
    builder = StateGraph(IntentState)
    builder.add_node("redis_dict", redis_dict_node)
    builder.add_node("intent_classify", intent_classify_node)
    builder.add_node("vectorize", vectorize_node)
    builder.add_edge(START, "redis_dict")
    builder.add_edge("redis_dict", "intent_classify")
    builder.add_edge("intent_classify", "vectorize")
    builder.add_edge("vectorize", END)
    return builder.compile()


_intent_graph = _build_graph()


async def run_intent_search_agent(req: IntentSearchRequest) -> IntentSearchResponse:
    t0 = time.perf_counter()
    final_state = await _intent_graph.ainvoke({"request": req, "trace_nodes": []})
    latency = round((time.perf_counter() - t0) * 1000, 2)
    engine = final_state.get("engine", "fallback")
    metrics_store.record("intent_search_agent", engine, latency)
    return IntentSearchResponse(
        engine=engine,
        degraded=(engine != "llm"),
        latencyMs=latency,
        traceNodes=final_state.get("trace_nodes", []),
        data=final_state["parsed"],
    )
