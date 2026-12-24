package com.jobmeet.analytics.controller;

import com.jobmeet.analytics.entity.DailyFunnelMetrics;
import com.jobmeet.analytics.repository.DailyFunnelMetricsRepository;
import com.jobmeet.common.ai.PythonAiClient;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final DailyFunnelMetricsRepository repo;
    private final PythonAiClient aiClient;

    public AnalyticsController(
            DailyFunnelMetricsRepository repo,
            @Value("${jobmeet.ai.service-url:http://127.0.0.1:8200}") String aiUrl
    ) {
        this.repo = repo;
        this.aiClient = new PythonAiClient(aiUrl, 35000);
    }

    private Long resolveAuthorizedCompanyId(Long requestedCompanyId, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权访问企业招聘漏斗数据");
        }
        if (ctx.isRecruiter()) {
            if (ctx.companyId() == null) {
                throw new BizException(40300, "当前招聘账号未绑定企业");
            }
            if (requestedCompanyId != null && !ctx.companyId().equals(requestedCompanyId)) {
                throw new BizException(40300, "无权访问其他企业的数据漏斗");
            }
            return ctx.companyId();
        }
        return requestedCompanyId != null ? requestedCompanyId : (ctx.isAdmin() ? 0L : 1L);
    }

    @GetMapping("/funnel")
    public Result<Map<String, Object>> funnel(
            @RequestParam(required = false) Long companyId,
            HttpServletRequest request
    ) {
        Long effectiveCompanyId = resolveAuthorizedCompanyId(companyId, request);
        List<DailyFunnelMetrics> daily;
        if (effectiveCompanyId == 0L) {
            Map<java.time.LocalDate, List<DailyFunnelMetrics>> byDate = new java.util.TreeMap<>();
            for (DailyFunnelMetrics row : repo.findAll()) {
                if (row.getMetricDate() != null && (row.getCompanyId() == null || row.getCompanyId() != 0L)) {
                    byDate.computeIfAbsent(row.getMetricDate(), k -> new java.util.ArrayList<>()).add(row);
                }
            }
            daily = byDate.entrySet().stream().map(entry -> {
                List<DailyFunnelMetrics> rows = entry.getValue();
                DailyFunnelMetrics agg = new DailyFunnelMetrics();
                agg.setMetricDate(entry.getKey());
                agg.setCompanyId(0L);
                agg.setJobViews(rows.stream().mapToInt(DailyFunnelMetrics::getJobViews).sum());
                agg.setApplicationsCount(rows.stream().mapToInt(DailyFunnelMetrics::getApplicationsCount).sum());
                agg.setScreenedCount(rows.stream().mapToInt(DailyFunnelMetrics::getScreenedCount).sum());
                agg.setInterviewsCount(rows.stream().mapToInt(DailyFunnelMetrics::getInterviewsCount).sum());
                agg.setOffersCount(rows.stream().mapToInt(DailyFunnelMetrics::getOffersCount).sum());
                agg.setHiredCount(rows.stream().mapToInt(DailyFunnelMetrics::getHiredCount).sum());
                agg.setAiCallsTotal(rows.stream().mapToInt(DailyFunnelMetrics::getAiCallsTotal).sum());
                agg.setAiFallbackCount(rows.stream().mapToInt(DailyFunnelMetrics::getAiFallbackCount).sum());
                double dateAvg = rows.stream()
                        .filter(r -> r.getAvgMatchScore() != null && r.getAvgMatchScore() > 0)
                        .mapToDouble(DailyFunnelMetrics::getAvgMatchScore)
                        .average()
                        .orElse(0.0);
                agg.setAvgMatchScore(Math.round(dateAvg * 10.0) / 10.0);
                return agg;
            }).toList();
        } else {
            daily = repo.findByCompanyIdOrderByMetricDateAsc(effectiveCompanyId);
        }
        int views = daily.stream().mapToInt(DailyFunnelMetrics::getJobViews).sum();
        int apps = daily.stream().mapToInt(DailyFunnelMetrics::getApplicationsCount).sum();
        int screened = daily.stream().mapToInt(DailyFunnelMetrics::getScreenedCount).sum();
        int interviews = daily.stream().mapToInt(DailyFunnelMetrics::getInterviewsCount).sum();
        int offers = daily.stream().mapToInt(DailyFunnelMetrics::getOffersCount).sum();
        int hired = daily.stream().mapToInt(DailyFunnelMetrics::getHiredCount).sum();
        int aiCalls = daily.stream().mapToInt(DailyFunnelMetrics::getAiCallsTotal).sum();
        int aiFallbacks = daily.stream().mapToInt(DailyFunnelMetrics::getAiFallbackCount).sum();
        double avgScore = daily.isEmpty() ? 0.0 :
                Math.round(daily.stream()
                        .filter(r -> r.getAvgMatchScore() != null && r.getAvgMatchScore() > 0)
                        .mapToDouble(DailyFunnelMetrics::getAvgMatchScore)
                        .average()
                        .orElse(0.0) * 10.0) / 10.0;

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("jobViews", views);
        totals.put("applicationsCount", apps);
        totals.put("screenedCount", screened);
        totals.put("interviewsCount", interviews);
        totals.put("offersCount", offers);
        totals.put("hiredCount", hired);
        totals.put("avgMatchScore", avgScore);
        totals.put("aiCallsTotal", aiCalls);
        totals.put("aiFallbackCount", aiFallbacks);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("companyId", effectiveCompanyId);
        result.put("totals", totals);
        result.put("daily", daily);
        return Result.ok(result);
    }

    /**
     * 对接 Python 智能体 7（招聘数据分析与预测 Agent），输出转化瓶颈诊断与招满周期预测。
     */
    @PostMapping("/ai-forecast")
    public Result<Map<String, Object>> aiForecast(
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request
    ) {
        Map<String, Object> safeBody = body != null ? body : Map.of();
        Long requestedCompanyId = parseLongObj(safeBody.get("companyId"));
        Long companyId = resolveAuthorizedCompanyId(requestedCompanyId, request);
        Long parsedHc = parseLongObj(safeBody.get("openHeadcount"));
        int openHeadcount = Math.max(1, parsedHc != null ? parsedHc.intValue() : 5);
        Object rawName = safeBody.get("companyName");
        String defaultName = companyId == 0L ? "全平台" : "星云智创科技有限公司";
        String companyName = (rawName != null && !String.valueOf(rawName).isBlank()) ? String.valueOf(rawName).trim() : defaultName;

        Map<String, Object> funnelTotals;
        if (safeBody.get("funnel") instanceof Map<?, ?> clientFunnel && !clientFunnel.isEmpty()) {
            funnelTotals = new LinkedHashMap<>();
            clientFunnel.forEach((k, v) -> funnelTotals.put(String.valueOf(k), v));
        } else {
            @SuppressWarnings("unchecked")
            Map<String, Object> dbTotals = (Map<String, Object>) funnel(companyId, request).data().getOrDefault("totals", Map.of());
            funnelTotals = dbTotals;
        }
        Map<String, Object> req = Map.of(
                "companyName", companyName,
                "openHeadcount", openHeadcount,
                "funnel", funnelTotals
        );
        Optional<Map<String, Object>> aiResp = aiClient.post("/api/v1/analytics/forecast", req);
        if (aiResp.isPresent()) {
            return Result.ok(aiResp.get());
        }

        int views = funnelTotals.get("jobViews") instanceof Number n ? n.intValue() : 0;
        int apps = funnelTotals.get("applicationsCount") instanceof Number n ? n.intValue() : 0;
        int screened = funnelTotals.get("screenedCount") instanceof Number n ? n.intValue() : 0;
        int interviews = funnelTotals.get("interviewsCount") instanceof Number n ? n.intValue() : 0;
        int offers = funnelTotals.get("offersCount") instanceof Number n ? n.intValue() : 0;
        int hired = funnelTotals.get("hiredCount") instanceof Number n ? n.intValue() : 0;
        int aiCalls = funnelTotals.get("aiCallsTotal") instanceof Number n ? n.intValue() : 0;
        int aiFallbacks = funnelTotals.get("aiFallbackCount") instanceof Number n ? n.intValue() : 0;

        double applyRate = views > 0 ? Math.round((apps * 1000.0) / views) / 10.0 : 0.0;
        double screenPassRate = apps > 0 ? Math.round((screened * 1000.0) / apps) / 10.0 : 0.0;
        double interviewRate = screened > 0 ? Math.round((interviews * 1000.0) / screened) / 10.0 : 0.0;
        double offerAcceptRate = offers > 0 ? Math.round((hired * 1000.0) / offers) / 10.0 : 0.0;
        double aiFallbackRate = aiCalls > 0 ? Math.round((aiFallbacks * 10000.0) / aiCalls) / 100.0 : 0.0;
        int predictedFillDays = Math.max(5, Math.min(60, (int) Math.round(openHeadcount / Math.max(0.15, hired / 7.0))));

        Map<String, Object> fallbackData = new LinkedHashMap<>();
        fallbackData.put("applyRate", applyRate);
        fallbackData.put("screenPassRate", screenPassRate);
        fallbackData.put("interviewConversionRate", interviewRate);
        fallbackData.put("offerAcceptRate", offerAcceptRate);
        fallbackData.put("aiFallbackRate", aiFallbackRate);
        fallbackData.put("predictedFillDays", predictedFillDays);
        fallbackData.put("bottlenecks", List.of("AI 分析服务暂未连接，当前由 Java 本地规则计算漏斗指标。"));
        fallbackData.put("recommendations", List.of("请检查 Python AI 服务 (8200) 连通性后重试深度瓶颈诊断。"));
        fallbackData.put("executiveSummary", String.format("【%s】本地汇总：投递转化率 %.1f%%，预计 %d 天完成 %d 个 HC 招聘。",
                companyName, applyRate, predictedFillDays, openHeadcount));
        fallbackData.put("funnel", funnelTotals);

        Map<String, Object> wrapped = new LinkedHashMap<>();
        wrapped.put("engine", "java-local-fallback");
        wrapped.put("degraded", true);
        wrapped.put("data", fallbackData);
        return Result.ok(wrapped);
    }

    private Long parseLongObj(Object val) {
        if (val instanceof Number n) return n.longValue();
        if (val instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
