package com.jobmeet.interview.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.ai.PythonAiClient;
import com.jobmeet.common.client.HiringRecords;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.idempotency.IdempotencyGuard;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.interview.entity.InterviewSession;
import com.jobmeet.interview.entity.JobOffer;
import com.jobmeet.interview.repository.InterviewSessionRepository;
import com.jobmeet.interview.repository.JobOfferRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;

@RestController
public class InterviewAndOfferController {

    private final InterviewSessionRepository interviewRepo;
    private final JobOfferRepository offerRepo;
    private final ObjectMapper objectMapper;
    private final PythonAiClient aiClient;
    private final HiringRecords records;
    private final IdempotencyGuard turnLockGuard = new IdempotencyGuard();
    private final String internalToken;
    private final String selfCallbackBase;

    public InterviewAndOfferController(
            InterviewSessionRepository interviewRepo,
            JobOfferRepository offerRepo,
            ObjectMapper objectMapper,
            HiringRecords records,
            @Value("${jobmeet.ai.service-url:http://127.0.0.1:8200}") String aiUrl,
            @Value("${INTERNAL_CALLBACK_TOKEN}") String internalToken,
            @Value("${jobmeet.self-url:http://127.0.0.1:8106}") String selfCallbackBase
    ) {
        this.interviewRepo = interviewRepo;
        this.offerRepo = offerRepo;
        this.objectMapper = objectMapper;
        this.records = records;
        this.aiClient = new PythonAiClient(aiUrl, 40000);
        this.internalToken = internalToken;
        this.selfCallbackBase = selfCallbackBase;
    }

    public record InviteInterviewRequest(
            @NotNull Long applicationId,
            @NotNull Long jobId,
            @NotBlank String jobTitle,
            Long companyId,
            Long recruiterId,
            @NotNull Long candidateId,
            @NotBlank String candidateName,
            Integer maxRounds
    ) {}

    public record CandidateAnswerRequest(
            String answer,
            List<String> jobSkills,
            String resumeSummary
    ) {}

    public record ScoreCallbackRequest(
            @NotBlank String eventId,
            @NotNull Double overallScore,
            @NotBlank String recommendation,
            String engine,
            Map<String, Object> report
    ) {}

    public record CreateOfferRequest(
            @NotNull Long applicationId,
            Long interviewId,
            @NotNull Long jobId,
            @NotBlank String jobTitle,
            Long companyId,
            String companyName,
            @NotNull Long candidateId,
            @NotBlank String candidateName,
            @NotNull Integer salaryMonthlyK,
            Integer monthsPerYear,
            String onboardDate,
            String offerLetter
    ) {}

    @GetMapping("/api/interviews")
    public Result<List<InterviewSession>> listInterviews(
            @RequestParam(required = false) Long companyId,
            @RequestParam(required = false) Long candidateId,
            HttpServletRequest request
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            if (companyId != null) {
                throw new BizException(40300, "求职者无权查看企业面试列表");
            }
            if (candidateId != null && ctx.userId() != null && !ctx.userId().equals(candidateId)) {
                throw new BizException(40300, "无权查看他人面试记录");
            }
            Long ownId = ctx.userId() != null ? ctx.userId() : candidateId;
            return Result.ok(ownId != null ? interviewRepo.findByCandidateIdOrderByCreatedAtDesc(ownId) : List.of());
        }
        if (ctx.isRecruiter()) {
            if (ctx.companyId() == null) {
                throw new BizException(40300, "当前招聘账号未绑定企业");
            }
            if (companyId != null && !ctx.companyId().equals(companyId)) {
                throw new BizException(40300, "无权查看其他企业面试列表");
            }
            List<InterviewSession> own = interviewRepo.findByCompanyIdOrderByCreatedAtDesc(ctx.companyId());
            if (candidateId != null) {
                return Result.ok(own.stream().filter(s -> candidateId.equals(s.getCandidateId())).toList());
            }
            return Result.ok(own);
        }
        if (companyId != null) {
            return Result.ok(interviewRepo.findByCompanyIdOrderByCreatedAtDesc(companyId));
        }
        if (candidateId != null) {
            return Result.ok(interviewRepo.findByCandidateIdOrderByCreatedAtDesc(candidateId));
        }
        return Result.ok(interviewRepo.findAll());
    }

    @GetMapping("/api/interviews/{id}")
    public Result<InterviewSession> getInterview(@PathVariable Long id, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        InterviewSession session = interviewRepo.findById(id)
                .orElseThrow(() -> new BizException(40400, "面试会话不存在: " + id));
        if (ctx.isCandidate() && (ctx.userId() == null || !ctx.userId().equals(session.getCandidateId()))) {
            throw new BizException(40300, "无权访问他人面试会话");
        }
        if (ctx.isRecruiter() && (ctx.companyId() == null || !ctx.companyId().equals(session.getCompanyId()))) {
            throw new BizException(40300, "无权访问其他企业面试会话");
        }
        return Result.ok(session);
    }

    @GetMapping("/api/interviews/progress/{applicationId}")
    public Result<Map<String, Object>> progress(@PathVariable Long applicationId, HttpServletRequest request) {
        var ctx = UserContext.fromRequest(request);
        boolean completed = interviewRepo.findByApplicationIdOrderByCreatedAtDesc(applicationId).stream()
                .anyMatch(s -> "COMPLETED".equals(s.getStatus()) && s.getOverallScore() != null
                        && visible(ctx, s.getCandidateId(), s.getCompanyId()));
        String offer = offerRepo.findByApplicationId(applicationId)
                .filter(o -> visible(ctx, o.getCandidateId(), o.getCompanyId()))
                .map(JobOffer::getStatus).orElse("");
        return Result.ok(Map.of("completed", completed, "offer", offer));
    }

    private boolean visible(UserContext ctx, Long candidateId, Long companyId) {
        return ctx.isAdmin() || (ctx.isCandidate() && candidateId.equals(ctx.userId()))
                || (ctx.isRecruiter() && companyId.equals(ctx.companyId()));
    }

    private com.fasterxml.jackson.databind.JsonNode verifyApplication(UserContext ctx, Long id, Long jobId,
                                                                     Long candidateId, Long companyId) {
        var app = records.application(ctx, id);
        if (app.path("jobId").asLong() != jobId || app.path("candidateId").asLong() != candidateId
                || (companyId != null && app.path("companyId").asLong() != companyId)) {
            throw new BizException(40300, "职位、候选人或企业与投递记录不一致");
        }
        return app;
    }

    @PostMapping("/api/interviews")
    public Result<InterviewSession> invite(@Valid @RequestBody InviteInterviewRequest req, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权发起面试邀约");
        }
        if (ctx.isRecruiter() && ctx.companyId() == null) {
            throw new BizException(40300, "当前招聘账号未绑定企业，无法发起面试邀约");
        }
        int maxRounds = req.maxRounds() != null ? req.maxRounds() : 5;
        if (maxRounds < 1 || maxRounds > 10) {
            throw new BizException(40001, "面试轮次必须在 1 到 10 之间");
        }
        String key = "interview-invite:" + req.applicationId();
        String token = turnLockGuard.tryAcquireToken(key, Duration.ofSeconds(30));
        if (token == null) {
            throw new BizException(40902, "正在创建该投递的面试邀约，请勿重复提交");
        }
        try {
            return createInvitation(req, ctx, maxRounds);
        } finally {
            turnLockGuard.release(key, token);
        }
    }

    private Result<InterviewSession> createInvitation(InviteInterviewRequest req, UserContext ctx, int maxRounds) {
        boolean hasActive = interviewRepo.findByApplicationIdOrderByCreatedAtDesc(req.applicationId()).stream()
                .anyMatch(s -> !"CANCELLED".equalsIgnoreCase(s.getStatus()));
        if (hasActive) {
            throw new BizException(40902, "该投递已存在面试会话，请勿重复发起邀约");
        }
        var app = verifyApplication(ctx, req.applicationId(), req.jobId(), req.candidateId(), req.companyId());
        if (!Set.of("SCREENED", "INTERVIEW_INVITED").contains(app.path("status").asText())) {
            throw new BizException(40901, "当前投递不处于可邀约阶段");
        }

        InterviewSession session = new InterviewSession();
        session.setApplicationId(req.applicationId());
        session.setJobId(req.jobId());
        session.setJobTitle(app.path("jobTitle").asText());
        session.setCompanyId(app.path("companyId").asLong());
        session.setRecruiterId(ctx.userId());
        session.setCandidateId(req.candidateId());
        session.setCandidateName(app.path("candidateName").asText());
        session.setInterviewType("AI_INTERVIEW");
        session.setStatus("INVITED");
        session.setCurrentStage("OPENING");
        session.setCurrentRound(0);
        session.setMaxRounds(maxRounds);
        session.setScheduledAt(LocalDateTime.now().plusHours(1));
        session.setMessagesJson("[]");
        return Result.ok("AI 面试邀约已发出", interviewRepo.save(session));
    }

    /**
     * AI 面试多轮交互入口：首次调用触发开场提问，后续调用提交候选人作答、由 Python 智能体 5 评分/追问/推进阶段并生成评估报告。
     */
    @PostMapping("/api/interviews/{id}/turn")
    public Result<Map<String, Object>> interviewTurn(
            @PathVariable Long id,
            @RequestBody(required = false) CandidateAnswerRequest req,
            HttpServletRequest request
    ) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        String lockKey = "interview-turn:" + id;
        if (!ctx.isCandidate()) throw new BizException(40300, "仅候选人本人可作答");
        String lockToken = turnLockGuard.tryAcquireToken(lockKey, Duration.ofSeconds(45));
        if (lockToken == null) {
            throw new BizException(40902, "当前轮次正在评估中，请勿重复提交");
        }
        try {
        InterviewSession session = interviewRepo.findById(id)
                .orElseThrow(() -> new BizException(40400, "面试会话不存在: " + id));
        if (ctx.isCandidate() && (ctx.userId() == null || !ctx.userId().equals(session.getCandidateId()))) {
            throw new BizException(40300, "无权操作他人面试会话");
        }
        if ("CANCELLED".equals(session.getStatus())) {
            throw new BizException(40901, "该面试会话已取消，无法继续作答");
        }
        if ("COMPLETED".equals(session.getStatus())) {
            return Result.ok("面试已完成", Map.of("session", session));
        }

        String answer = req != null ? req.answer() : null;
        if (session.getCurrentRound() > 0 && (answer == null || answer.isBlank())) {
            throw new BizException(40001, "请输入您的回答内容后再提交");
        }

        List<Map<String, Object>> history = objectMapper.readValue(
                (session.getMessagesJson() != null && !session.getMessagesJson().isBlank()) ? session.getMessagesJson() : "[]",
                new TypeReference<>() {}
        );

        Map<String, Object> aiPayload = new LinkedHashMap<>();
        aiPayload.put("interviewId", session.getId());
        aiPayload.put("applicationId", session.getApplicationId());
        aiPayload.put("jobTitle", session.getJobTitle());
        aiPayload.put("jobSkills", req != null && req.jobSkills() != null ? req.jobSkills() : List.of("Java", "Python", "LangGraph", "Kafka"));
        aiPayload.put("candidateName", session.getCandidateName());
        aiPayload.put("resumeSummary", req != null && req.resumeSummary() != null ? req.resumeSummary() : "");
        aiPayload.put("currentStage", session.getCurrentStage());
        aiPayload.put("currentRound", session.getCurrentRound());
        aiPayload.put("maxRounds", session.getMaxRounds());
        aiPayload.put("history", history);
        aiPayload.put("candidateAnswer", session.getCurrentRound() > 0 ? answer : null);
        aiPayload.put("callbackUrl", selfCallbackBase + "/internal/interviews/" + session.getId() + "/score-callback");

        String previousStage = session.getCurrentStage();
        int previousRound = session.getCurrentRound();
        Optional<Map<String, Object>> aiResp = aiClient.post(
                "/api/v1/interview/turn",
                aiPayload,
                Map.of(UserContext.HEADER_INTERNAL_TOKEN, internalToken)
        );
        if (aiResp.isEmpty() || !(aiResp.get().get("data") instanceof Map<?, ?> turnData)
                || !(turnData.get("isCompleted") instanceof Boolean done)
                || !(turnData.get("nextRound") instanceof Number)
                || (done ? !(turnData.get("report") instanceof Map<?, ?>)
                         : !(turnData.get("question") instanceof String q) || q.isBlank())) {
            // 服务不可用时保留当前轮次和作答机会，不能生成固定分数和录用建议。
            throw new BizException(50301, "面试评估服务暂不可用，请保留回答并稍后重试");
        }
        String engine = Objects.toString(aiResp.get().get("engine"), "fallback");

        // 重新加载最新持久化实体，防止覆盖 Python 异步/同步回调期间已写入的 callbackEventId 与评分字段
        InterviewSession latest = interviewRepo.findById(id).orElse(session);

        if (previousRound > 0 && answer != null && !answer.isBlank()) {
            Map<String, Object> candMsg = new LinkedHashMap<>();
            candMsg.put("role", "candidate");
            candMsg.put("stage", previousStage);
            candMsg.put("content", answer.trim());
            candMsg.put("score", turnData.get("answerScore"));
            if (turnData.get("answerFeedback") != null) {
                candMsg.put("feedback", String.valueOf(turnData.get("answerFeedback")));
            }
            history.add(candMsg);
        }
        boolean completed = Boolean.TRUE.equals(turnData.get("isCompleted"));
        Object rawNextStage = turnData.get("nextStage");
        String safeNextStage = truncate(
                rawNextStage != null && !String.valueOf(rawNextStage).isBlank() ? String.valueOf(rawNextStage) : latest.getCurrentStage(),
                32
        );
        if (!completed && turnData.get("question") != null && !String.valueOf(turnData.get("question")).isBlank()) {
            Map<String, Object> aiMsg = new LinkedHashMap<>();
            aiMsg.put("role", "interviewer");
            aiMsg.put("stage", safeNextStage != null ? safeNextStage : "FUNDAMENTALS");
            aiMsg.put("content", String.valueOf(turnData.get("question")));
            aiMsg.put("isFollowUp", Boolean.TRUE.equals(turnData.get("isFollowUp")));
            history.add(aiMsg);
        }

        latest.setMessagesJson(objectMapper.writeValueAsString(history));
        latest.setCurrentStage(safeNextStage != null ? safeNextStage : latest.getCurrentStage());
        if (turnData.get("nextRound") instanceof Number n) {
            latest.setCurrentRound(n.intValue());
        }
        latest.setStatus(completed ? "COMPLETED" : "IN_PROGRESS");
        if (completed && turnData.get("report") instanceof Map<?, ?> reportMap) {
            if (latest.getEvaluationReportJson() == null) {
                latest.setEvaluationReportJson(objectMapper.writeValueAsString(reportMap));
            }
            if (latest.getOverallScore() == null && reportMap.get("overallScore") instanceof Number sc) {
                latest.setOverallScore(sc.doubleValue());
            }
            if (latest.getRecommendation() == null && reportMap.get("recommendation") != null) {
                latest.setRecommendation(truncate(String.valueOf(reportMap.get("recommendation")), 32));
            }
            if (latest.getScoreEngine() == null) {
                latest.setScoreEngine(truncate(engine, 32));
            }
        }
        latest.setUpdatedAt(LocalDateTime.now());
        InterviewSession saved = interviewRepo.save(latest);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("session", saved);
        response.put("turn", turnData);
        response.put("engine", engine);
        return Result.ok(response);
        } finally {
            turnLockGuard.release(lockKey, lockToken);
        }
    }

    /**
     * Python AI 面试官评分回调接口（幂等防重 + X-Internal-Token 校验）。
     */
    @PostMapping("/internal/interviews/{id}/score-callback")
    public Result<InterviewSession> scoreCallback(
            @PathVariable Long id,
            @RequestHeader(value = UserContext.HEADER_INTERNAL_TOKEN, required = false) String token,
            @Valid @RequestBody ScoreCallbackRequest req
    ) throws Exception {
        if (!internalToken.equals(token)) {
            throw new BizException(40300, "非法内部回调凭证");
        }
        if (req.overallScore() < 0.0 || req.overallScore() > 100.0) {
            throw new BizException(40001, "面试总分超出有效范围 [0, 100]");
        }
        InterviewSession session = interviewRepo.findById(id)
                .orElseThrow(() -> new BizException(40400, "面试会话不存在: " + id));
        if (req.eventId().equals(session.getCallbackEventId())) {
            return Result.ok("幂等忽略：重复评分回调", session);
        }
        session.setCallbackEventId(truncate(req.eventId(), 64));
        session.setOverallScore(req.overallScore());
        session.setRecommendation(truncate(req.recommendation(), 32));
        session.setScoreEngine(truncate(req.engine() != null ? req.engine() : "fallback", 32));
        session.setEvaluationReportJson(req.report() != null ? objectMapper.writeValueAsString(req.report()) : null);
        session.setStatus("COMPLETED");
        session.setUpdatedAt(LocalDateTime.now());
        return Result.ok("面试评估报告回调已持久化", interviewRepo.save(session));
    }

    // ==================== Offer 发放与入职闭环 ====================

    @GetMapping("/api/offers")
    public Result<List<JobOffer>> listOffers(
            @RequestParam(required = false) Long candidateId,
            @RequestParam(required = false) Long companyId,
            HttpServletRequest request
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            if (companyId != null) {
                throw new BizException(40300, "无权查看企业 Offer 列表");
            }
            if (candidateId != null && ctx.userId() != null && !ctx.userId().equals(candidateId)) {
                throw new BizException(40300, "无权查看他人 Offer");
            }
            Long ownId = ctx.userId() != null ? ctx.userId() : candidateId;
            return Result.ok(ownId != null ? offerRepo.findByCandidateIdOrderByCreatedAtDesc(ownId) : List.of());
        }
        if (ctx.isRecruiter()) {
            if (ctx.companyId() == null) {
                throw new BizException(40300, "当前招聘账号未绑定企业");
            }
            if (companyId != null && !ctx.companyId().equals(companyId)) {
                throw new BizException(40300, "无权查看其他企业 Offer 列表");
            }
            List<JobOffer> own = offerRepo.findByCompanyIdOrderByCreatedAtDesc(ctx.companyId());
            if (candidateId != null) {
                return Result.ok(own.stream().filter(o -> candidateId.equals(o.getCandidateId())).toList());
            }
            return Result.ok(own);
        }
        if (candidateId != null) {
            return Result.ok(offerRepo.findByCandidateIdOrderByCreatedAtDesc(candidateId));
        }
        if (companyId != null) {
            return Result.ok(offerRepo.findByCompanyIdOrderByCreatedAtDesc(companyId));
        }
        return Result.ok(offerRepo.findAll());
    }

    @PostMapping("/api/offers")
    public Result<JobOffer> createOffer(@Valid @RequestBody CreateOfferRequest req, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权发放 Offer");
        }
        if (ctx.isRecruiter() && ctx.companyId() == null) {
            throw new BizException(40300, "当前招聘账号未绑定企业，无法发放 Offer");
        }
        if (req.salaryMonthlyK() <= 0) {
            throw new BizException(40001, "月薪必须为正数");
        }
        int months = req.monthsPerYear() != null ? req.monthsPerYear() : 15;
        if (months < 12 || months > 24) {
            throw new BizException(40001, "年薪月数必须在 12 到 24 之间");
        }
        LocalDate onboardDate;
        try {
            onboardDate = (req.onboardDate() != null && !req.onboardDate().isBlank())
                    ? LocalDate.parse(req.onboardDate().trim())
                    : LocalDate.now().plusDays(14);
        } catch (DateTimeParseException ex) {
            throw new BizException(40001, "入职日期格式无效，应为 YYYY-MM-DD");
        }
        if (offerRepo.findByApplicationId(req.applicationId()).isPresent()) {
            throw new BizException(40902, "该投递已发放过 Offer，请勿重复发放");
        }
        var app = verifyApplication(ctx, req.applicationId(), req.jobId(), req.candidateId(), req.companyId());
        if (!"EVALUATED".equals(app.path("status").asText())) {
            throw new BizException(40901, "面试评估完成后才能发放 Offer");
        }
        var completed = interviewRepo.findByApplicationIdOrderByCreatedAtDesc(req.applicationId()).stream()
                .filter(s -> "COMPLETED".equals(s.getStatus()) && s.getOverallScore() != null)
                .filter(s -> req.interviewId() == null || req.interviewId().equals(s.getId()))
                .filter(s -> req.jobId().equals(s.getJobId()) && req.candidateId().equals(s.getCandidateId())
                        && s.getCompanyId().equals(app.path("companyId").asLong()))
                .findFirst().orElseThrow(() -> new BizException(40901, "未找到本次投递对应的已完成面试"));

        JobOffer offer = new JobOffer();
        offer.setApplicationId(req.applicationId());
        offer.setInterviewId(completed.getId());
        offer.setJobId(req.jobId());
        offer.setJobTitle(app.path("jobTitle").asText());
        offer.setCompanyId(app.path("companyId").asLong());
        offer.setCompanyName(req.companyName() != null && !req.companyName().isBlank() ? req.companyName() : "星云智创科技有限公司");
        offer.setCandidateId(req.candidateId());
        offer.setCandidateName(app.path("candidateName").asText());
        offer.setSalaryMonthlyK(req.salaryMonthlyK());
        offer.setMonthsPerYear(months);
        offer.setOnboardDate(onboardDate);
        offer.setOfferLetter(req.offerLetter() != null && !req.offerLetter().isBlank() ? req.offerLetter()
                : String.format("尊敬的 %s：恭喜您通过【%s】全部面试考核，诚邀您加入 %s，月薪 %dK × %d 薪！",
                offer.getCandidateName(), offer.getJobTitle(), offer.getCompanyName(), req.salaryMonthlyK(), offer.getMonthsPerYear()));
        offer.setStatus("SENT");
        return Result.ok("Offer 已发放", offerRepo.save(offer));
    }

    @PostMapping("/api/offers/{id}/respond")
    @Transactional
    public Result<JobOffer> respondOffer(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            HttpServletRequest request
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        JobOffer offer = offerRepo.findById(id)
                .orElseThrow(() -> new BizException(40400, "Offer 不存在: " + id));
        if (!ctx.isCandidate()) {
            throw new BizException(40300, "仅候选人本人可回复 Offer");
        }
        if (ctx.isCandidate() && (ctx.userId() == null || !ctx.userId().equals(offer.getCandidateId()))) {
            throw new BizException(40300, "无权操作他人 Offer");
        }
        if (!"SENT".equals(offer.getStatus())) {
            throw new BizException(40901, "当前 Offer 状态为 " + offer.getStatus() + "，不可重复操作");
        }
        String rawAction = body != null ? body.get("action") : null;
        String action = Objects.toString(rawAction, "").trim().toUpperCase();
        if ("ACCEPT".equals(action) || "ACCEPTED".equals(action)) {
            offer.setStatus("ACCEPTED");
        } else if ("DECLINE".equals(action) || "DECLINED".equals(action)) {
            offer.setStatus("DECLINED");
        } else {
            throw new BizException("不支持的 Offer 操作: " + action);
        }
        offer.setUpdatedAt(LocalDateTime.now());
        return Result.ok("Offer 状态已更新", offerRepo.save(offer));
    }

    private String truncate(String val, int maxLen) {
        if (val == null) return null;
        return val.length() > maxLen ? val.substring(0, maxLen) : val;
    }
}
