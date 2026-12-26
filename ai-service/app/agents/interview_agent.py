"""智能体 5：AI 面试官智能体 (LangGraph 条件分支状态机：开场 / 追问 / 推进阶段 / 评估报告 + 评分回调)."""

import time
from typing import Literal, TypedDict
from langgraph.graph import END, START, StateGraph
from pydantic import BaseModel, Field

from app.core.callback import post_internal_callback
from app.core.llm_factory import invoke_llm_json
from app.core.metrics import metrics_store
from app.fallback.engine import INTERVIEW_STAGES, _score_candidate_answer, fallback_interview_turn
from app.schemas.contracts import (
    InterviewEvaluationReport,
    InterviewTurnData,
    InterviewTurnRequest,
    InterviewTurnResponse,
)


class _InterviewOpeningLLMOutput(BaseModel):
    question: str = Field(min_length=1)


class _InterviewTurnLLMOutput(BaseModel):
    nextStage: Literal["OPENING", "FUNDAMENTALS", "PROJECT_DEEP_DIVE", "ARCHITECTURE"] = "FUNDAMENTALS"
    isFollowUp: bool = False
    question: str = Field(min_length=1)
    answerScore: float = Field(ge=0, le=100)
    answerFeedback: str = ""


class _InterviewFinalLLMOutput(BaseModel):
    answerScore: float = Field(ge=0, le=100)
    answerFeedback: str = ""
    report: InterviewEvaluationReport


class InterviewUpdate(TypedDict, total=False):
    callback_authorized: bool
    turn_data: InterviewTurnData
    engine: str
    callback_delivered: bool | None
    trace_nodes: list[str]


class InterviewState(InterviewUpdate):
    request: InterviewTurnRequest


def _route_phase(state: InterviewState) -> Literal["opening", "evaluate_and_next", "finalize_report"]:
    req = state["request"]
    if req.currentRound == 0 or not (req.candidateAnswer and req.candidateAnswer.strip()):
        return "opening"
    if req.currentRound >= req.maxRounds:
        return "finalize_report"
    return "evaluate_and_next"


def _compute_hire_recommendation(score: float) -> Literal["STRONG_HIRE", "HIRE", "HOLD", "NO_HIRE"]:
    if score >= 85:
        return "STRONG_HIRE"
    if score >= 74:
        return "HIRE"
    if score >= 62:
        return "HOLD"
    return "NO_HIRE"


def _last_turn_was_followup(req: InterviewTurnRequest) -> bool:
    interviewer_msgs = [m for m in req.history if m.role == "interviewer"]
    if not interviewer_msgs:
        return False
    last_msg = interviewer_msgs[-1]
    if "追问" in last_msg.content:
        return True
    if len(interviewer_msgs) >= 2 and interviewer_msgs[-1].stage == interviewer_msgs[-2].stage and last_msg.stage != "ARCHITECTURE":
        return True
    return False


async def router_node(state: InterviewState) -> InterviewUpdate:
    return {"trace_nodes": [*state.get("trace_nodes", []), "stage_router"]}


async def opening_node(state: InterviewState) -> InterviewUpdate:
    req = state["request"]
    prompt = (
        f"岗位：{req.jobTitle}，技能要求：{req.jobSkills}\n"
        f"候选人：{req.candidateName}，简历摘要：{req.resumeSummary[:1000]}\n"
        "请生成专业、友好的首轮 AI 面试开场问题（question 字段）。"
    )
    llm_res, engine = await invoke_llm_json(
        system_prompt="你是资深技术面试官 AI，请生成本轮开场问题。",
        user_prompt=prompt,
        schema_model=_InterviewOpeningLLMOutput,
    )
    fallback_data = fallback_interview_turn(req)
    question = (
        llm_res.question.strip()
        if llm_res is not None and llm_res.question and llm_res.question.strip()
        else fallback_data.question
    )
    data = InterviewTurnData(
        nextStage="OPENING",
        nextRound=1,
        isCompleted=False,
        isFollowUp=False,
        question=question,
        answerScore=None,
        answerFeedback=None,
        report=None,
    )
    return {
        "turn_data": data,
        "engine": engine,
        "trace_nodes": [*state.get("trace_nodes", []), f"opening:{engine}"],
    }


async def evaluate_and_next_node(state: InterviewState) -> InterviewUpdate:
    req = state["request"]
    history_text = "\n".join(
        f"[{m.role}/{m.stage}" + (f"/score={m.score}" if m.score is not None else "") + f"] {m.content}"
        for m in req.history[-6:]
    )
    disallow_followup = _last_turn_was_followup(req)
    followup_hint = (
        "上一轮已经进行过追问，本轮必须推进到下一阶段（isFollowUp=false）。"
        if disallow_followup
        else "若回答非常简略或缺少关键工程细节则追问（isFollowUp=true，保持当前阶段），否则推进到下一阶段（isFollowUp=false）。"
    )
    prompt = (
        f"岗位：{req.jobTitle}，技能：{req.jobSkills}\n"
        f"当前阶段：{req.currentStage}，当前轮次：{req.currentRound}/{req.maxRounds}\n"
        f"历史对话：\n{history_text}\n"
        f"候选人本轮回答：{req.candidateAnswer}\n"
        f"请给出本轮评分 answerScore(0-100)、简短评语 answerFeedback，{followup_hint}"
        "nextStage 必须严格取 OPENING / FUNDAMENTALS / PROJECT_DEEP_DIVE / ARCHITECTURE 之一，不得倒退阶段。"
    )
    llm_res, engine = await invoke_llm_json(
        system_prompt="你是 AI 技术面试官，能精准识别回答漏洞并动态决定追问或推进面试阶段。",
        user_prompt=prompt,
        schema_model=_InterviewTurnLLMOutput,
    )
    fallback_data = fallback_interview_turn(req)
    if llm_res is None:
        data = fallback_data
    else:
        active_stages = INTERVIEW_STAGES[:-1]
        try:
            curr_idx = active_stages.index(req.currentStage)
        except ValueError:
            curr_idx = min(req.currentRound, len(active_stages) - 1)
        default_advance_stage = active_stages[min(curr_idx + 1, len(active_stages) - 1)]

        is_followup = bool(llm_res.isFollowUp) and not disallow_followup
        if is_followup:
            next_stage = active_stages[curr_idx]
        else:
            llm_stage = llm_res.nextStage if llm_res.nextStage in active_stages else default_advance_stage
            llm_idx = active_stages.index(llm_stage)
            # 防止倒退阶段或停留在前序阶段
            if llm_idx <= curr_idx and curr_idx < len(active_stages) - 1:
                next_stage = default_advance_stage
            else:
                next_stage = active_stages[max(curr_idx, llm_idx)]

        ans_score = round(max(0.0, min(100.0, float(llm_res.answerScore))), 1)
        ans_feedback = (llm_res.answerFeedback or "").strip()
        if not ans_feedback and req.candidateAnswer:
            _, default_fb, _ = _score_candidate_answer(req.candidateAnswer, req.jobSkills)
            ans_feedback = default_fb
        question = (llm_res.question or "").strip() or fallback_data.question
        data = InterviewTurnData(
            nextStage=next_stage,
            nextRound=req.currentRound + 1,
            isCompleted=False,
            isFollowUp=is_followup,
            question=question,
            answerScore=ans_score,
            answerFeedback=ans_feedback,
            report=None,
        )
    return {
        "turn_data": data,
        "engine": engine,
        "trace_nodes": [*state.get("trace_nodes", []), f"evaluate_and_next:{engine}"],
    }


async def finalize_report_node(state: InterviewState) -> InterviewUpdate:
    req = state["request"]
    history_text = "\n".join(
        f"[{m.role}/{m.stage}" + (f"/score={m.score}" if m.score is not None else "") + f"] {m.content}"
        for m in req.history
    )
    prompt = (
        f"岗位：{req.jobTitle}，技能：{req.jobSkills}，候选人：{req.candidateName}\n"
        f"完整面试对话（含历史每轮评分）：\n{history_text}\n最后一轮回答：{req.candidateAnswer}\n"
        "请完成最后一轮评分 answerScore(0-100)、answerFeedback，并输出完整结构化 AI 面试评估报告 report"
        "（recommendation 严格取 STRONG_HIRE / HIRE / HOLD / NO_HIRE，与 overallScore 一致）。"
    )
    llm_res, engine = await invoke_llm_json(
        system_prompt="你是企业级 AI 面试评估官，请依据完整面试记录输出客观严谨的多维评分与录用建议报告。",
        user_prompt=prompt,
        schema_model=_InterviewFinalLLMOutput,
    )
    if llm_res is None:
        data = fallback_interview_turn(req)
        engine = "fallback"
    else:
        ans_score = round(max(0.0, min(100.0, float(llm_res.answerScore))), 1)
        ans_feedback = (llm_res.answerFeedback or "").strip()
        if not ans_feedback and req.candidateAnswer:
            _, default_fb, _ = _score_candidate_answer(req.candidateAnswer, req.jobSkills)
            ans_feedback = default_fb
        rep = llm_res.report
        overall = round(max(0.0, min(100.0, float(rep.overallScore))), 1)
        normalized_report = rep.model_copy(
            update={
                "overallScore": overall,
                "technicalDepth": round(max(0.0, min(100.0, float(rep.technicalDepth))), 1),
                "architectureDesign": round(max(0.0, min(100.0, float(rep.architectureDesign))), 1),
                "communication": round(max(0.0, min(100.0, float(rep.communication))), 1),
                "problemSolving": round(max(0.0, min(100.0, float(rep.problemSolving))), 1),
                "recommendation": _compute_hire_recommendation(overall),
                "highlights": rep.highlights or [f"完成全部 {req.currentRound} 轮面试评估"],
                "risks": rep.risks or ["建议终面结合业务场景进一步复核"],
                "summary": (rep.summary or "").strip() or f"候选人【{req.candidateName}】综合得分 {overall} 分。",
            }
        )
        data = InterviewTurnData(
            isCompleted=True,
            isFollowUp=False,
            nextStage="CLOSING",
            nextRound=req.currentRound,
            question=None,
            answerScore=ans_score,
            answerFeedback=ans_feedback,
            report=normalized_report,
        )
    return {
        "turn_data": data,
        "engine": engine,
        "trace_nodes": [*state.get("trace_nodes", []), f"finalize_report:{engine}"],
    }


async def score_callback_node(state: InterviewState) -> InterviewUpdate:
    req = state["request"]
    if "turn_data" not in state:
        raise RuntimeError("评分回调前缺少面试结果")
    data = state["turn_data"]
    if not data.isCompleted or not req.callbackUrl or data.report is None:
        return {"callback_delivered": None, "trace_nodes": [*state.get("trace_nodes", []), "score_callback:skipped"]}
    if not state.get("callback_authorized", True):
        return {"callback_delivered": False, "trace_nodes": [*state.get("trace_nodes", []), "score_callback:unauthorized"]}

    payload = {
        "interviewId": req.interviewId,
        "applicationId": req.applicationId,
        "eventId": f"interview-score-{req.interviewId}-r{req.currentRound}",
        "overallScore": data.report.overallScore,
        "recommendation": data.report.recommendation,
        "engine": state.get("engine", "fallback"),
        "report": data.report.model_dump(),
    }
    ok = await post_internal_callback(req.callbackUrl, payload, retries=2)
    return {
        "callback_delivered": ok,
        "trace_nodes": [*state.get("trace_nodes", []), f"score_callback:{'ok' if ok else 'failed'}"],
    }


def _build_graph():
    builder = StateGraph(InterviewState)
    builder.add_node("router", router_node)
    builder.add_node("opening", opening_node)
    builder.add_node("evaluate_and_next", evaluate_and_next_node)
    builder.add_node("finalize_report", finalize_report_node)
    builder.add_node("score_callback", score_callback_node)

    builder.add_edge(START, "router")
    builder.add_conditional_edges(
        "router",
        _route_phase,
        {
            "opening": "opening",
            "evaluate_and_next": "evaluate_and_next",
            "finalize_report": "finalize_report",
        },
    )
    builder.add_edge("opening", END)
    builder.add_edge("evaluate_and_next", END)
    builder.add_edge("finalize_report", "score_callback")
    builder.add_edge("score_callback", END)
    return builder.compile()


_interview_graph = _build_graph()


async def run_interview_agent(req: InterviewTurnRequest, *, callback_authorized: bool = True) -> InterviewTurnResponse:
    t0 = time.perf_counter()
    final_state = await _interview_graph.ainvoke(
        {"request": req, "callback_authorized": callback_authorized, "trace_nodes": []}
    )
    latency = round((time.perf_counter() - t0) * 1000, 2)
    engine = final_state.get("engine", "fallback")
    metrics_store.record("interview_agent", engine, latency)
    return InterviewTurnResponse(
        engine=engine,
        degraded=(engine != "llm"),
        latencyMs=latency,
        traceNodes=final_state.get("trace_nodes", []),
        data=final_state["turn_data"],
        callbackDelivered=final_state.get("callback_delivered"),
    )
