"""智能体 4：人岗智能匹配与评估 Agent (向量检索 + LLM 语义评估 + 规则权重兜底 + 异步回调)."""

import time
import uuid
from typing import Literal, TypedDict
from langgraph.graph import END, START, StateGraph
from pydantic import BaseModel, Field

from app.core.callback import post_internal_callback
from app.core.embeddings import cosine_similarity, embed_texts
from app.core.llm_factory import invoke_llm_json
from app.core.metrics import metrics_store
from app.fallback.engine import (
    RECOMMENDATION_LABELS,
    compute_match_recommendation,
    fallback_match_evaluate,
)
from app.schemas.contracts import (
    MatchEvaluateRequest,
    MatchEvaluateResponse,
    MatchEvaluationResult,
)


class _MatchLLMOutput(BaseModel):
    overallScore: float = Field(ge=0, le=100)
    skillScore: float = Field(ge=0, le=100)
    experienceScore: float = Field(ge=0, le=100)
    educationScore: float = Field(ge=0, le=100)
    matchedSkills: list[str] = Field(default_factory=list)
    missingSkills: list[str] = Field(default_factory=list)
    strengths: list[str] = Field(default_factory=list)
    gaps: list[str] = Field(default_factory=list)
    recommendation: Literal["STRONG_RECOMMEND", "RECOMMEND", "BORDERLINE", "NOT_RECOMMEND"]
    summary: str = ""


class MatchUpdate(TypedDict, total=False):
    callback_authorized: bool
    vector_sim: float
    baseline: MatchEvaluationResult
    result: MatchEvaluationResult
    engine: str
    callback_delivered: bool | None
    trace_nodes: list[str]


class MatchState(MatchUpdate):
    request: MatchEvaluateRequest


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


async def vector_similarity_node(state: MatchState) -> MatchUpdate:
    req = state["request"]
    job_text = f"{req.jobTitle} {' '.join(req.jobSkills)} {req.jobDescription}".strip()
    cand_text = f"{' '.join(req.candidateSkills)} {req.resumeSummary}".strip()
    vecs, vec_engine = await embed_texts([job_text, cand_text])
    v_job, v_cand = vecs[0], vecs[1]
    sim = cosine_similarity(v_job, v_cand, neural=(vec_engine == "llm"))
    base = fallback_match_evaluate(req)
    recomputed_overall = round(
        min(
            100.0,
            max(
                0.0,
                base.skillScore * 0.50
                + base.experienceScore * 0.25
                + base.educationScore * 0.15
                + (sim * 100.0) * 0.10,
            ),
        ),
        1,
    )
    recomputed_rec = compute_match_recommendation(recomputed_overall)
    baseline = base.model_copy(
        update={
            "vectorSimilarity": sim,
            "overallScore": recomputed_overall,
            "recommendation": recomputed_rec,
            "summary": f"候选人【{req.candidateName}】与岗位【{req.jobTitle}】综合匹配度 {recomputed_overall} 分（{RECOMMENDATION_LABELS.get(recomputed_rec, recomputed_rec)}）。",
        }
    )
    return {
        "vector_sim": sim,
        "baseline": baseline,
        "trace_nodes": [*state.get("trace_nodes", []), f"vector_similarity:{vec_engine}"],
    }


async def evaluate_node(state: MatchState) -> MatchUpdate:
    req = state["request"]
    if "baseline" not in state:
        raise RuntimeError("缺少规则基准结果")
    baseline = state["baseline"]
    prompt = (
        f"岗位：{req.jobTitle}（城市：{req.jobCity}，经验：{req.jobExperience}，学历：{req.jobEducation}）\n"
        f"岗位技能：{req.jobSkills}\n岗位描述：{req.jobDescription[:1500]}\n\n"
        f"候选人：{req.candidateName}（城市：{req.candidateCity}，经验：{req.candidateExperienceYears}年，学历：{req.candidateEducation}）\n"
        f"候选人技能：{req.candidateSkills}\n简历摘要：{req.resumeSummary[:1500]}\n"
        f"向量相似度参考：{state.get('vector_sim', 0.0)}；规则基准分：{baseline.overallScore}\n"
        "规范约束：recommendation 必须严格与 overallScore 一致（>=85 STRONG_RECOMMEND, >=72 RECOMMEND, >=58 BORDERLINE, <58 NOT_RECOMMEND）；"
        "matchedSkills 与 missingSkills 不得重复交叠。"
    )
    llm_res, engine = await invoke_llm_json(
        system_prompt="你是精准招聘评估智能体，请客观计算候选人与岗位的多维度匹配得分（0-100），给出优势、短板及推荐等级。",
        user_prompt=prompt,
        schema_model=_MatchLLMOutput,
    )
    if llm_res is None:
        result = baseline
    else:
        matched = _dedup_ci(llm_res.matchedSkills)
        matched_lower = {s.lower() for s in matched}
        missing = [s for s in _dedup_ci(llm_res.missingSkills) if s.lower() not in matched_lower]
        overall = round(max(0.0, min(100.0, float(llm_res.overallScore))), 1)
        expected_rec = compute_match_recommendation(overall)
        result = MatchEvaluationResult(
            overallScore=overall,
            skillScore=round(max(0.0, min(100.0, float(llm_res.skillScore))), 1),
            experienceScore=round(max(0.0, min(100.0, float(llm_res.experienceScore))), 1),
            educationScore=round(max(0.0, min(100.0, float(llm_res.educationScore))), 1),
            vectorSimilarity=state.get("vector_sim", baseline.vectorSimilarity),
            matchedSkills=matched,
            missingSkills=missing,
            strengths=llm_res.strengths or baseline.strengths,
            gaps=llm_res.gaps or baseline.gaps,
            recommendation=expected_rec,
            summary=(llm_res.summary or "").strip() or baseline.summary,
        )
    return {
        "result": result,
        "engine": engine,
        "trace_nodes": [*state.get("trace_nodes", []), f"match_evaluate:{engine}"],
    }


async def callback_node(state: MatchState) -> MatchUpdate:
    req = state["request"]
    if not req.callbackUrl or req.applicationId is None:
        return {"callback_delivered": None, "trace_nodes": [*state.get("trace_nodes", []), "callback:skipped"]}
    if not state.get("callback_authorized", True):
        return {"callback_delivered": False, "trace_nodes": [*state.get("trace_nodes", []), "callback:unauthorized"]}

    if "result" not in state:
        raise RuntimeError("匹配回调前缺少评估结果")
    payload = {
        "applicationId": req.applicationId,
        "eventId": req.eventId or f"match-{req.applicationId}-{uuid.uuid4().hex[:8]}",
        "matchScore": state["result"].overallScore,
        "engine": state.get("engine", "fallback"),
        "detail": state["result"].model_dump(),
    }
    ok = await post_internal_callback(req.callbackUrl, payload)
    return {
        "callback_delivered": ok,
        "trace_nodes": [*state.get("trace_nodes", []), f"callback:{'ok' if ok else 'failed'}"],
    }


def _build_graph():
    builder = StateGraph(MatchState)
    builder.add_node("vector_similarity", vector_similarity_node)
    builder.add_node("evaluate", evaluate_node)
    builder.add_node("callback", callback_node)
    builder.add_edge(START, "vector_similarity")
    builder.add_edge("vector_similarity", "evaluate")
    builder.add_edge("evaluate", "callback")
    builder.add_edge("callback", END)
    return builder.compile()


_match_graph = _build_graph()


async def run_matching_agent(req: MatchEvaluateRequest, *, callback_authorized: bool = True) -> MatchEvaluateResponse:
    t0 = time.perf_counter()
    final_state = await _match_graph.ainvoke(
        {"request": req, "callback_authorized": callback_authorized, "trace_nodes": []}
    )
    latency = round((time.perf_counter() - t0) * 1000, 2)
    engine = final_state.get("engine", "fallback")
    metrics_store.record("matching_agent", engine, latency)
    return MatchEvaluateResponse(
        engine=engine,
        degraded=(engine != "llm"),
        latencyMs=latency,
        traceNodes=final_state.get("trace_nodes", []),
        data=final_state["result"],
        callbackDelivered=final_state.get("callback_delivered"),
    )
