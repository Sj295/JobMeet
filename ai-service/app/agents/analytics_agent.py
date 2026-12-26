"""智能体 7：招聘数据分析与招满周期预测 Agent (LangGraph StateGraph)."""

import time
from typing import TypedDict
from langgraph.graph import END, START, StateGraph
from pydantic import BaseModel, Field

from app.core.llm_factory import invoke_llm_json
from app.core.metrics import metrics_store
from app.fallback.engine import fallback_analytics_forecast
from app.schemas.contracts import (
    AnalyticsForecastData,
    AnalyticsForecastRequest,
    AnalyticsForecastResponse,
)


class _AnalyticsInsightLLMOutput(BaseModel):
    predictedFillDays: int = Field(ge=1, le=180)
    bottlenecks: list[str] = Field(default_factory=list)
    recommendations: list[str] = Field(default_factory=list)
    executiveSummary: str = Field(min_length=1)


class AnalyticsUpdate(TypedDict, total=False):
    baseline: AnalyticsForecastData
    result: AnalyticsForecastData
    engine: str
    trace_nodes: list[str]


class AnalyticsState(AnalyticsUpdate):
    request: AnalyticsForecastRequest


async def compute_metrics_node(state: AnalyticsState) -> AnalyticsUpdate:
    """精确数值指标一律由程序确定性计算，杜绝大模型算术幻觉。"""
    baseline = fallback_analytics_forecast(state["request"])
    return {
        "baseline": baseline,
        "trace_nodes": [*state.get("trace_nodes", []), "deterministic_metrics"],
    }


async def forecast_insight_node(state: AnalyticsState) -> AnalyticsUpdate:
    req = state["request"]
    if "baseline" not in state:
        raise RuntimeError("缺少规则基准结果")
    base = state["baseline"]
    f = req.funnel
    prompt = (
        f"企业/范围：{req.companyName}，在招 HC：{req.openHeadcount}\n"
        f"原始数据：浏览={f.jobViews}，投递={f.applicationsCount}，初筛通过={f.screenedCount}，"
        f"面试={f.interviewsCount}，发Offer={f.offersCount}，入职={f.hiredCount}，平均匹配分={f.avgMatchScore}\n"
        f"精确转化率：投递转化率={base.applyRate}%，初筛通过率={base.screenPassRate}%，"
        f"面试转化率={base.interviewConversionRate}%，Offer接受率={base.offerAcceptRate}%，"
        f"AI降级率={base.aiFallbackRate}%，规则预估招满天数={base.predictedFillDays}天\n"
        "请给出预计招满天数（predictedFillDays，5-60之间整数）、关键瓶颈诊断（bottlenecks）、可执行优化建议（recommendations）与管理层摘要（executiveSummary）。"
    )
    llm_res, engine = await invoke_llm_json(
        system_prompt="你是招聘数据运营与人力资源预测分析师，请给出可落地的招聘漏斗瓶颈分析与改进策略。",
        user_prompt=prompt,
        schema_model=_AnalyticsInsightLLMOutput,
    )
    if llm_res is None:
        result = base
    else:
        predicted_days = max(5, min(60, int(llm_res.predictedFillDays)))
        result = base.model_copy(
            update={
                "predictedFillDays": predicted_days,
                "bottlenecks": llm_res.bottlenecks or base.bottlenecks,
                "recommendations": llm_res.recommendations or base.recommendations,
                "executiveSummary": (llm_res.executiveSummary or "").strip() or base.executiveSummary,
            }
        )
    return {
        "result": result,
        "engine": engine,
        "trace_nodes": [*state.get("trace_nodes", []), f"insight:{engine}"],
    }


def _build_graph():
    builder = StateGraph(AnalyticsState)
    builder.add_node("compute_metrics", compute_metrics_node)
    builder.add_node("forecast_insight", forecast_insight_node)
    builder.add_edge(START, "compute_metrics")
    builder.add_edge("compute_metrics", "forecast_insight")
    builder.add_edge("forecast_insight", END)
    return builder.compile()


_analytics_graph = _build_graph()


async def run_analytics_agent(req: AnalyticsForecastRequest) -> AnalyticsForecastResponse:
    t0 = time.perf_counter()
    final_state = await _analytics_graph.ainvoke({"request": req, "trace_nodes": []})
    latency = round((time.perf_counter() - t0) * 1000, 2)
    engine = final_state.get("engine", "fallback")
    metrics_store.record("analytics_agent", engine, latency)
    return AnalyticsForecastResponse(
        engine=engine,
        degraded=(engine != "llm"),
        latencyMs=latency,
        traceNodes=final_state.get("trace_nodes", []),
        data=final_state["result"],
    )
