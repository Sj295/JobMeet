package com.jobmeet.bff.controller;

import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.function.Supplier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * BFF 聚合层：并行编排多个 Java 业务微服务与 Python AI 服务，为招聘端/应聘端/管理端提供一次往返的聚合视图。
 * 任一下游非关键依赖超时或不可用时局部降级，不影响主面板渲染。
 */
@RestController
@RequestMapping("/api/bff")
public class BffAggregationController {

    private static final Logger log = LoggerFactory.getLogger(BffAggregationController.class);

    private final RestClient restClient;
    private final ExecutorService ioExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final String companyServiceUrl;
    private final String jobServiceUrl;
    private final String resumeServiceUrl;
    private final String applicationServiceUrl;
    private final String interviewServiceUrl;
    private final String notificationServiceUrl;
    private final String analyticsServiceUrl;
    private final String aiServiceUrl;

    public BffAggregationController(
            @Value("${jobmeet.services.company:http://127.0.0.1:8102}") String companyServiceUrl,
            @Value("${jobmeet.services.job:http://127.0.0.1:8103}") String jobServiceUrl,
            @Value("${jobmeet.services.resume:http://127.0.0.1:8104}") String resumeServiceUrl,
            @Value("${jobmeet.services.application:http://127.0.0.1:8105}") String applicationServiceUrl,
            @Value("${jobmeet.services.interview:http://127.0.0.1:8106}") String interviewServiceUrl,
            @Value("${jobmeet.services.notification:http://127.0.0.1:8108}") String notificationServiceUrl,
            @Value("${jobmeet.services.analytics:http://127.0.0.1:8109}") String analyticsServiceUrl,
            @Value("${jobmeet.services.ai:http://127.0.0.1:8200}") String aiServiceUrl
    ) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(4));
        this.restClient = RestClient.builder().requestFactory(factory).build();
        this.companyServiceUrl = companyServiceUrl;
        this.jobServiceUrl = jobServiceUrl;
        this.resumeServiceUrl = resumeServiceUrl;
        this.applicationServiceUrl = applicationServiceUrl;
        this.interviewServiceUrl = interviewServiceUrl;
        this.notificationServiceUrl = notificationServiceUrl;
        this.analyticsServiceUrl = analyticsServiceUrl;
        this.aiServiceUrl = aiServiceUrl;
    }

    @GetMapping("/recruiter/dashboard")
    public Result<Map<String, Object>> recruiterDashboard(
            HttpServletRequest request,
            @RequestParam(required = false) Long companyId
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.role() != null && !ctx.isRecruiter() && !ctx.isAdmin()) {
            throw new BizException(40300, "仅招聘方或管理员可访问企业工作台");
        }
        if (ctx.isRecruiter() && ctx.companyId() == null) {
            throw new BizException(40300, "当前招聘账号未绑定企业，请先完成企业入驻");
        }
        Long cid = ctx.isRecruiter()
                ? ctx.companyId()
                : (companyId != null ? companyId : (ctx.companyId() != null ? ctx.companyId() : 1L));
        Long uid = ctx.userId() != null ? ctx.userId() : 1L;
        Map<String, String> forwardHeaders = extractForwardHeaders(request);
        var batch = new Batch();

        CompletableFuture<Object> jobsF = CompletableFuture.supplyAsync(
                () -> batch.data(jobServiceUrl + "/api/jobs?companyId=" + cid, forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> appsF = CompletableFuture.supplyAsync(
                () -> batch.data(applicationServiceUrl + "/api/applications/company/" + cid, forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> interviewsF = CompletableFuture.supplyAsync(
                () -> batch.data(interviewServiceUrl + "/api/interviews?companyId=" + cid, forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> offersF = CompletableFuture.supplyAsync(
                () -> batch.data(interviewServiceUrl + "/api/offers?companyId=" + cid, forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> funnelF = CompletableFuture.supplyAsync(
                () -> batch.data(analyticsServiceUrl + "/api/analytics/funnel?companyId=" + cid, forwardHeaders, Map.of()), ioExecutor);
        CompletableFuture<Object> notifsF = CompletableFuture.supplyAsync(
                () -> batch.data(notificationServiceUrl + "/api/notifications?userId=" + uid, forwardHeaders, List.of()), ioExecutor);

        CompletableFuture.allOf(jobsF, appsF, interviewsF, offersF, funnelF, notifsF).join();

        Object jobs = jobsF.join();
        Object apps = appsF.join();
        Object interviews = interviewsF.join();
        Object offers = offersF.join();
        Object reconciledFunnel = reconcileFunnelWithLive(funnelF.join(), jobs, apps, interviews, offers, null);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("companyId", cid);
        result.put("jobs", jobs);
        result.put("applications", apps);
        result.put("interviews", interviews);
        result.put("offers", offers);
        result.put("funnel", reconciledFunnel);
        result.put("notifications", notifsF.join());
        result.put("partial", batch.partial);
        return Result.ok(result);
    }

    @GetMapping("/candidate/workspace")
    public Result<Map<String, Object>> candidateWorkspace(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.role() != null && !ctx.isCandidate() && !ctx.isAdmin()) {
            throw new BizException(40300, "仅求职者或管理员可访问求职者工作台");
        }
        Long uid = ctx.userId() != null ? ctx.userId() : 2L;
        Map<String, String> forwardHeaders = extractForwardHeaders(request);
        var batch = new Batch();

        CompletableFuture<Object> resumesF = CompletableFuture.supplyAsync(
                () -> batch.data(resumeServiceUrl + "/api/resumes?userId=" + uid, forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> appsF = CompletableFuture.supplyAsync(
                () -> batch.data(applicationServiceUrl + "/api/applications/candidate/" + uid, forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> interviewsF = CompletableFuture.supplyAsync(
                () -> batch.data(interviewServiceUrl + "/api/interviews?candidateId=" + uid, forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> offersF = CompletableFuture.supplyAsync(
                () -> batch.data(interviewServiceUrl + "/api/offers?candidateId=" + uid, forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> notifsF = CompletableFuture.supplyAsync(
                () -> batch.data(notificationServiceUrl + "/api/notifications?userId=" + uid, forwardHeaders, List.of()), ioExecutor);

        CompletableFuture.allOf(resumesF, appsF, interviewsF, offersF, notifsF).join();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userId", uid);
        result.put("resumes", resumesF.join());
        result.put("applications", appsF.join());
        result.put("interviews", interviewsF.join());
        result.put("offers", offersF.join());
        result.put("notifications", notifsF.join());
        result.put("partial", batch.partial);
        return Result.ok(result);
    }

    @GetMapping("/admin/overview")
    public Result<Map<String, Object>> adminOverview(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.role() != null && !ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可访问全局总览");
        }
        Map<String, String> forwardHeaders = extractForwardHeaders(request);
        var batch = new Batch();

        CompletableFuture<Object> companiesF = CompletableFuture.supplyAsync(
                () -> batch.data(companyServiceUrl + "/api/companies", forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> jobsF = CompletableFuture.supplyAsync(
                () -> batch.data(jobServiceUrl + "/api/jobs", forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> appsF = CompletableFuture.supplyAsync(
                () -> batch.data(applicationServiceUrl + "/api/applications", forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> interviewsF = CompletableFuture.supplyAsync(
                () -> batch.data(interviewServiceUrl + "/api/interviews", forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> offersF = CompletableFuture.supplyAsync(
                () -> batch.data(interviewServiceUrl + "/api/offers", forwardHeaders, List.of()), ioExecutor);
        CompletableFuture<Object> funnelF = CompletableFuture.supplyAsync(
                () -> batch.data(analyticsServiceUrl + "/api/analytics/funnel?companyId=0", forwardHeaders, Map.of()), ioExecutor);
        CompletableFuture<Object> aiHealthF = CompletableFuture.supplyAsync(
                () -> batch.raw(aiServiceUrl + "/api/v1/health", Map.of("status", "DEGRADED")), ioExecutor);
        CompletableFuture<Object> aiMetricsF = CompletableFuture.supplyAsync(
                () -> batch.raw(aiServiceUrl + "/api/v1/metrics", Map.of()), ioExecutor);

        CompletableFuture.allOf(companiesF, jobsF, appsF, interviewsF, offersF, funnelF, aiHealthF, aiMetricsF).join();

        Object jobs = jobsF.join();
        Object aiMetrics = aiMetricsF.join();
        Object reconciledFunnel = reconcileFunnelWithLive(
                funnelF.join(), jobs, appsF.join(), interviewsF.join(), offersF.join(), aiMetrics
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("companies", companiesF.join());
        result.put("jobs", jobs);
        result.put("funnel", reconciledFunnel);
        result.put("aiHealth", aiHealthF.join());
        result.put("aiMetrics", aiMetrics);
        result.put("partial", batch.partial);
        return Result.ok(result);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> reconcileFunnelWithLive(
            Object funnelObj,
            Object jobsObj,
            Object appsObj,
            Object interviewsObj,
            Object offersObj,
            Object aiMetricsObj
    ) {
        Map<String, Object> funnelMap = new LinkedHashMap<>();
        if (funnelObj instanceof Map<?, ?> raw) {
            raw.forEach((k, v) -> funnelMap.put(String.valueOf(k), v));
        }
        Map<String, Object> totals = new LinkedHashMap<>();
        if (funnelMap.get("totals") instanceof Map<?, ?> rawTotals) {
            rawTotals.forEach((k, v) -> totals.put(String.valueOf(k), v));
        }

        List<Map<String, Object>> jobs = asMapList(jobsObj);
        List<Map<String, Object>> apps = asMapList(appsObj);
        List<Map<String, Object>> interviews = asMapList(interviewsObj);
        List<Map<String, Object>> offers = asMapList(offersObj);

        int liveViews = 0;
        for (Map<String, Object> j : jobs) {
            liveViews += toInt(j.get("viewCount"));
        }
        int liveApps = apps.size();
        int liveScreened = 0;
        int liveInterviewStageApps = 0;
        int liveOfferStageApps = 0;
        int liveHired = 0;
        double scoreSum = 0.0;
        int scoreCount = 0;

        for (Map<String, Object> a : apps) {
            String status = a.get("status") != null ? String.valueOf(a.get("status")).toUpperCase() : "";
            boolean hasMatchScore = a.get("matchScore") instanceof Number;
            if (hasMatchScore || List.of("SCREENED", "INTERVIEW_INVITED", "AI_INTERVIEWING", "EVALUATED", "OFFER_SENT", "HIRED").contains(status)) {
                liveScreened++;
            }
            if (List.of("INTERVIEW_INVITED", "AI_INTERVIEWING", "EVALUATED", "OFFER_SENT", "HIRED").contains(status)) {
                liveInterviewStageApps++;
            }
            if (List.of("OFFER_SENT", "HIRED").contains(status)) {
                liveOfferStageApps++;
            }
            if ("HIRED".equals(status)) {
                liveHired++;
            }
            if (hasMatchScore) {
                scoreSum += ((Number) a.get("matchScore")).doubleValue();
                scoreCount++;
            }
        }

        int liveInterviews = Math.max(interviews.size(), liveInterviewStageApps);
        int liveOffers = Math.max(offers.size(), liveOfferStageApps);
        // 避免后续淘汰导致漏斗倒挂（初筛数不应小于已进入面试数）
        liveScreened = Math.max(liveScreened, liveInterviews);
        double liveAvgScore = scoreCount > 0
                ? Math.round((scoreSum / scoreCount) * 10.0) / 10.0
                : toDouble(totals.get("avgMatchScore"));

        int aiCallsTotal = toInt(totals.get("aiCallsTotal"));
        int aiFallbackCount = toInt(totals.get("aiFallbackCount"));
        if (aiMetricsObj instanceof Map<?, ?> am) {
            aiCallsTotal = Math.max(aiCallsTotal, toInt(am.get("totalCalls")));
            aiFallbackCount = Math.max(aiFallbackCount, toInt(am.get("fallbackCalls")));
        }

        totals.put("jobViews", liveViews);
        totals.put("applicationsCount", liveApps);
        totals.put("screenedCount", liveScreened);
        totals.put("interviewsCount", liveInterviews);
        totals.put("offersCount", liveOffers);
        totals.put("hiredCount", liveHired);
        totals.put("avgMatchScore", liveAvgScore);
        totals.put("aiCallsTotal", aiCallsTotal);
        totals.put("aiFallbackCount", aiFallbackCount);
        funnelMap.put("totals", totals);
        return funnelMap;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asMapList(Object obj) {
        if (!(obj instanceof List<?> list)) return List.of();
        return list.stream()
                .filter(item -> item instanceof Map<?, ?>)
                .map(item -> (Map<String, Object>) item)
                .toList();
    }

    private int toInt(Object val) {
        return val instanceof Number n ? n.intValue() : 0;
    }

    private double toDouble(Object val) {
        return val instanceof Number n ? n.doubleValue() : 0.0;
    }

    private Map<String, String> extractForwardHeaders(HttpServletRequest request) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (String name : List.of(
                UserContext.HEADER_USER_ID,
                UserContext.HEADER_USERNAME,
                UserContext.HEADER_ROLE,
                UserContext.HEADER_COMPANY_ID,
                "X-Trace-Id"
        )) {
            String value = request.getHeader(name);
            if (value != null && !value.isBlank()) {
                headers.put(name, value);
            }
        }
        return headers;
    }

    // 只重试一次超时的聚合 GET。连接拒绝或业务错误直接走局部降级。
    static <T> T readWithRetry(Supplier<T> get) {
        try {
            return get.get();
        } catch (ResourceAccessException ex) {
            if (!(ex.getCause() instanceof SocketTimeoutException)) throw ex;
            return get.get();
        }
    }

    private final class Batch {
        private volatile boolean partial;

        Object data(String url, Map<String, String> headers, Object fallback) {
            return fetch(url, headers, fallback, true);
        }

        Object raw(String url, Object fallback) {
            return fetch(url, Map.of(), fallback, false);
        }

        private Object fetch(String url, Map<String, String> headers, Object fallback, boolean unwrap) {
            try {
                Map<String, Object> body = readWithRetry(() -> restClient.get()
                        .uri(url)
                        .headers(h -> headers.forEach(h::set))
                        .retrieve()
                        .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
                if (body != null) {
                    Object value = unwrap ? body.get("data") : body;
                    if (value != null) return value;
                }
            } catch (RestClientException ex) {
                log.warn("BFF downstream GET {} unavailable: {}", url, ex.getClass().getSimpleName());
            }
            partial = true;
            return fallback;
        }
    }
}
