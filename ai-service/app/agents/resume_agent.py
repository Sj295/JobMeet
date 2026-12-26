"""智能体 3：简历解析与 AI 诊断 Agent (LangGraph StateGraph)."""

import time
from typing import TypedDict
from langgraph.graph import END, START, StateGraph
from pydantic import BaseModel, Field

from app.core.llm_factory import invoke_llm_json
from app.core.metrics import metrics_store
from app.core.redis_dict import dict_service
from app.fallback.engine import fallback_parse_resume
from app.schemas.contracts import ParsedResumeData, ResumeDiagnosis, ResumeParseRequest, ResumeParseResponse


class _ResumeLLMOutput(BaseModel):
    fullName: str = ""
    city: str = ""
    experienceYears: int | None = Field(default=None, ge=0, le=60)
    education: str = ""
    phone: str | None = None
    email: str | None = None
    skills: list[str] = Field(default_factory=list)
    summary: str = ""
    diagnosis: ResumeDiagnosis


class ResumeUpdate(TypedDict, total=False):
    baseline: ParsedResumeData
    dict_skills: list[str]
    result: ParsedResumeData
    engine: str
    trace_nodes: list[str]


class ResumeState(ResumeUpdate):
    request: ResumeParseRequest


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


async def rule_extract_node(state: ResumeState) -> ResumeUpdate:
    """前置确定性规则抽取，确保手机号、邮箱、技能词库零遗漏。"""
    req = state["request"]
    baseline = fallback_parse_resume(req)
    dict_skills = dict_service.match_terms(req.rawText).get("SKILL", [])
    return {
        "baseline": baseline,
        "dict_skills": dict_skills,
        "trace_nodes": [*state.get("trace_nodes", []), "rule_extract"],
    }


async def llm_diagnose_node(state: ResumeState) -> ResumeUpdate:
    req = state["request"]
    if "baseline" not in state:
        raise RuntimeError("缺少规则基准结果")
    baseline = state["baseline"]
    dict_skills = state.get("dict_skills", [])
    job_context = (
        f"目标职位要求（仅用于评估差距）：\n{req.jobDescription}\n"
        "请逐项对照职位要求，指出简历中已有的证据和需要补充的内容。不能将岗位要求写成候选人的技能或经历。\n"
        if req.jobDescription else ""
    )
    prompt = (
        f"目标岗位：{req.targetRole}\n"
        f"{job_context}"
        f"简历原文：\n{req.rawText[:4000]}\n\n"
        f"规则预抽取参考：姓名={baseline.fullName}, 词库命中技能={dict_skills}, 年限={baseline.experienceYears}年\n"
        "规范约束：education 仅返回标准学历短词（大专/本科/硕士/博士）；city 仅输出城市简称（不带'市'字）；"
        "skills 仅输出简历中真实具备的技能词；未提及的城市、学历用空字符串，未知工作年限用 null。"
        "summary 请凝练候选人核心背景与量化经历（120-260字）。"
    )
    llm_res, engine = await invoke_llm_json(
        system_prompt="你是资深技术面试官与简历诊断顾问，请结构化抽取简历关键信息并基于 STAR 法则给出 0-100 诊断分与改写建议。",
        user_prompt=prompt,
        schema_model=_ResumeLLMOutput,
    )
    if llm_res is None:
        result = baseline
    else:
        # 搜索词典包含宽泛别名（如“前端”→ Vue3），不能作为掌握技能的证据。
        merged_skills = _dedup_ci(llm_res.skills)
        city = (llm_res.city or "").strip()
        if city.endswith("市") and len(city) > 2:
            city = city[:-1]
        if not city:
            city = baseline.city
        education = (llm_res.education or "").strip()[:32] or baseline.education
        full_name = (llm_res.fullName or "").strip()[:32] or baseline.fullName
        exp_years = llm_res.experienceYears if llm_res.experienceYears is not None else baseline.experienceYears
        diag = llm_res.diagnosis
        normalized_diag = ResumeDiagnosis(
            score=max(0, min(100, int(diag.score))),
            strengths=diag.strengths or baseline.diagnosis.strengths,
            issues=diag.issues or baseline.diagnosis.issues,
            suggestions=diag.suggestions or baseline.diagnosis.suggestions,
        )
        result = ParsedResumeData(
            fullName=full_name,
            city=city,
            experienceYears=exp_years,
            education=education,
            phone=llm_res.phone or baseline.phone,
            email=llm_res.email or baseline.email,
            skills=merged_skills,
            summary=(llm_res.summary or "").strip() or baseline.summary,
            rawText=None,
            diagnosis=normalized_diag,
        )
    return {
        "result": result,
        "engine": engine,
        "trace_nodes": [*state.get("trace_nodes", []), f"diagnose:{engine}"],
    }


def _build_graph():
    builder = StateGraph(ResumeState)
    builder.add_node("rule_extract", rule_extract_node)
    builder.add_node("llm_diagnose", llm_diagnose_node)
    builder.add_edge(START, "rule_extract")
    builder.add_edge("rule_extract", "llm_diagnose")
    builder.add_edge("llm_diagnose", END)
    return builder.compile()


_resume_graph = _build_graph()


async def run_resume_agent(req: ResumeParseRequest) -> ResumeParseResponse:
    t0 = time.perf_counter()
    final_state = await _resume_graph.ainvoke({"request": req, "trace_nodes": []})
    latency = round((time.perf_counter() - t0) * 1000, 2)
    engine = final_state.get("engine", "fallback")
    metrics_store.record("resume_agent", engine, latency)
    return ResumeParseResponse(
        engine=engine,
        degraded=(engine != "llm"),
        latencyMs=latency,
        traceNodes=final_state.get("trace_nodes", []),
        data=final_state["result"],
    )
