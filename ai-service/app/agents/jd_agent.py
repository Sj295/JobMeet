"""智能体 1：JD 生成与岗位能力画像 Agent (LangGraph StateGraph)."""

import time
from typing import TypedDict
from langgraph.graph import END, START, StateGraph

from app.core.llm_factory import invoke_llm_json
from app.core.metrics import metrics_store
from app.core.redis_dict import dict_service
from app.fallback.engine import SENSITIVE_PATTERNS, fallback_generate_jd
from app.schemas.contracts import JDGeneratedBody, JDGenerateRequest, JDGenerateResponse


class JDState(TypedDict, total=False):
    request: JDGenerateRequest
    normalized_skills: list[str]
    generated: JDGeneratedBody
    engine: str
    trace_nodes: list[str]


def _dedup_case_insensitive(items: list[str]) -> list[str]:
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


async def normalize_node(state: JDState) -> JDState:
    req = state["request"]
    matched = dict_service.match_terms(f"{req.title} {' '.join(req.keywords)} {req.extraRequirements}")
    skills = _dedup_case_insensitive([*req.keywords, *matched["SKILL"]])
    return {
        "normalized_skills": skills,
        "trace_nodes": [*state.get("trace_nodes", []), "normalize_skills"],
    }


async def generate_node(state: JDState) -> JDState:
    req = state["request"]
    skills = state.get("normalized_skills", [])
    prompt = (
        f"岗位：{req.title}\n公司：{req.companyName}\n城市：{req.city}\n"
        f"经验：{req.experienceYears}，学历：{req.education}，薪资：{req.salaryMin}K-{req.salaryMax}K\n"
        f"参考技能：{', '.join(skills)}\n补充说明：{req.extraRequirements}"
    )
    llm_result, engine = await invoke_llm_json(
        system_prompt=(
            "你是资深技术招聘专家与组织架构顾问，请生成专业、无歧视、可直接发布的岗位 JD 与能力画像权重"
            "（skillWeight/experienceWeight/educationWeight/domainWeight 均为 0-1 小数且之和为 1.0）。"
        ),
        user_prompt=prompt,
        schema_model=JDGeneratedBody,
    )
    if llm_result is not None:
        merged_skills = _dedup_case_insensitive([*skills, *llm_result.skills]) or ["Java", "Python"]
        p = llm_result.persona
        weights = [max(0.0, float(p.skillWeight)), max(0.0, float(p.experienceWeight)), max(0.0, float(p.educationWeight)), max(0.0, float(p.domainWeight))]
        total_w = sum(weights)
        if total_w <= 0.0:
            sw, ew, edw, dw = 0.50, 0.25, 0.15, 0.10
        else:
            sw = round(weights[0] / total_w, 2)
            ew = round(weights[1] / total_w, 2)
            edw = round(weights[2] / total_w, 2)
            dw = round(max(0.0, 1.0 - sw - ew - edw), 2)
        core_skills = _dedup_case_insensitive(p.coreSkills) or merged_skills[:5]
        bonus_skills = _dedup_case_insensitive(p.bonusSkills) or (merged_skills[5:8] if len(merged_skills) > 5 else ["Docker", "Nacos"])
        ideal_profile = (p.idealProfile or "").strip() or (
            f"{req.city} · {req.experienceYears} · 精通 {'/'.join(core_skills[:3])} 的工程落地型人才"
        )
        normalized_persona = p.model_copy(
            update={
                "skillWeight": sw,
                "experienceWeight": ew,
                "educationWeight": edw,
                "domainWeight": dw,
                "coreSkills": core_skills,
                "bonusSkills": bonus_skills,
                "idealProfile": ideal_profile,
            }
        )
        fallback_jd = fallback_generate_jd(req)
        generated = llm_result.model_copy(
            update={
                "title": (llm_result.title or "").strip() or req.title,
                "description": (llm_result.description or "").strip() or fallback_jd.description,
                "requirements": (llm_result.requirements or "").strip() or fallback_jd.requirements,
                "skills": merged_skills,
                "persona": normalized_persona,
            }
        )
    else:
        generated = fallback_generate_jd(req)
    return {
        "generated": generated,
        "engine": engine,
        "trace_nodes": [*state.get("trace_nodes", []), f"generate_jd:{engine}"],
    }


async def compliance_guard_node(state: JDState) -> JDState:
    req = state["request"]
    generated = state["generated"]
    text = (
        f"{generated.title} {generated.description} {generated.requirements} "
        f"{generated.persona.idealProfile} {req.extraRequirements}"
    )
    flagged: list[str] = []
    for pat in SENSITIVE_PATTERNS:
        if pat in text:
            flagged.append(f"合规拦截提示：包含敏感限制词「{pat}」，请人工复核修改。")

    notes = [n.strip() for n in generated.complianceNotes if n and n.strip()]
    if flagged:
        # 触发违规提示时移除矛盾的“合规校验通过”说明
        notes = [n for n in notes if "合规校验通过" not in n]
        for fnote in flagged:
            if all(fnote != n for n in notes):
                notes.append(fnote)
    elif not notes:
        notes.append("合规校验通过")

    generated = generated.model_copy(update={"complianceNotes": notes})
    return {
        "generated": generated,
        "trace_nodes": [*state.get("trace_nodes", []), "compliance_guard"],
    }


def _build_graph():
    builder = StateGraph(JDState)
    builder.add_node("normalize", normalize_node)
    builder.add_node("generate", generate_node)
    builder.add_node("compliance_guard", compliance_guard_node)
    builder.add_edge(START, "normalize")
    builder.add_edge("normalize", "generate")
    builder.add_edge("generate", "compliance_guard")
    builder.add_edge("compliance_guard", END)
    return builder.compile()


_jd_graph = _build_graph()


async def run_jd_agent(req: JDGenerateRequest) -> JDGenerateResponse:
    t0 = time.perf_counter()
    final_state = await _jd_graph.ainvoke({"request": req, "trace_nodes": []})
    latency = round((time.perf_counter() - t0) * 1000, 2)
    engine = final_state.get("engine", "fallback")
    metrics_store.record("jd_agent", engine, latency)
    return JDGenerateResponse(
        engine=engine,
        degraded=(engine != "llm"),
        latencyMs=latency,
        traceNodes=final_state.get("trace_nodes", []),
        data=final_state["generated"],
    )
