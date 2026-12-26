package com.jobmeet.application.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.application.entity.ApplicationEventLog;
import com.jobmeet.application.entity.JobApplication;
import com.jobmeet.application.repository.ApplicationEventLogRepository;
import com.jobmeet.application.repository.JobApplicationRepository;
import com.jobmeet.common.ai.PythonAiClient;
import com.jobmeet.common.client.HiringRecords;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.idempotency.IdempotencyGuard;
import com.jobmeet.common.kafka.KafkaTopics;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.common.statemachine.ApplicationStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

@RestController
public class ApplicationController {

    private static final Logger log = LoggerFactory.getLogger(ApplicationController.class);

    private final JobApplicationRepository appRepo;
    private final ApplicationEventLogRepository logRepo;
    private final ObjectMapper objectMapper;
    private final IdempotencyGuard idempotencyGuard = new IdempotencyGuard();
    private final PythonAiClient aiClient;
    private final HiringRecords records;
    private final TransactionTemplate transactions;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final boolean kafkaEnabled;
    private final String internalToken;

    public ApplicationController(
            JobApplicationRepository appRepo,
            ApplicationEventLogRepository logRepo,
            ObjectMapper objectMapper,
            HiringRecords records,
            TransactionTemplate transactions,
            ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
            @Value("${jobmeet.ai.service-url:http://127.0.0.1:8200}") String aiUrl,
            @Value("${jobmeet.kafka.enabled:false}") boolean kafkaEnabled,
            @Value("${INTERNAL_CALLBACK_TOKEN}") String internalToken
    ) {
        this.appRepo = appRepo;
        this.logRepo = logRepo;
        this.objectMapper = objectMapper;
        this.records = records;
        this.transactions = transactions;
        this.kafkaTemplate = kafkaTemplateProvider.getIfAvailable();
        this.aiClient = new PythonAiClient(aiUrl, 40000);
        this.kafkaEnabled = kafkaEnabled;
        this.internalToken = internalToken;
    }

    public record SubmitApplicationRequest(
            @NotNull Long jobId,
            @NotBlank String jobTitle,
            Long companyId,
            Long recruiterId,
            Long candidateId,
            String candidateName,
            @NotNull Long resumeId,
            String idempotencyKey,
            List<String> jobSkills,
            List<String> candidateSkills,
            String resumeSummary,
            Integer candidateExperienceYears,
            String jobCity,
            String jobExperience,
            String jobEducation,
            String jobDescription,
            String candidateCity,
            String candidateEducation
    ) {
        public SubmitApplicationRequest(
                Long jobId,
                String jobTitle,
                Long companyId,
                Long recruiterId,
                Long candidateId,
                String candidateName,
                Long resumeId,
                String idempotencyKey,
                List<String> jobSkills,
                List<String> candidateSkills,
                String resumeSummary,
                Integer candidateExperienceYears
        ) {
            this(jobId, jobTitle, companyId, recruiterId, candidateId, candidateName, resumeId, idempotencyKey,
                    jobSkills, candidateSkills, resumeSummary, candidateExperienceYears,
                    null, null, null, null, null, null);
        }
    }

    public record TransitionRequest(
            @NotBlank String targetStatus,
            String remark
    ) {}

    public record MatchCallbackRequest(
            @NotBlank String eventId,
            @NotNull Double matchScore,
            String engine,
            Map<String, Object> detail
    ) {}

    @PostMapping("/api/applications")
    public Result<JobApplication> submit(@Valid @RequestBody SubmitApplicationRequest req, HttpServletRequest request) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isRecruiter()) {
            throw new BizException(40300, "招聘方账号不能提交求职投递");
        }
        if (ctx.userId() == null || (!ctx.isCandidate() && !ctx.isAdmin())) {
            throw new BizException(40300, "需要有效的求职者身份");
        }
        Long candId = req.candidateId() != null ? req.candidateId() : ctx.userId();
        if (ctx.isCandidate() && ctx.userId() != null && !ctx.userId().equals(candId)) {
            throw new BizException(40300, "不能代其他候选人提交投递");
        }
        String idemKey = (req.idempotencyKey() != null && !req.idempotencyKey().isBlank())
                ? req.idempotencyKey().trim()
                : "apply:" + candId + ":" + req.jobId();

        // 幂等检查 1：校验幂等键归属，防止跨用户通过猜测幂等键越权读取他人投递详情
        Optional<JobApplication> existingByKey = appRepo.findByIdempotencyKey(idemKey);
        if (existingByKey.isPresent()) {
            JobApplication found = existingByKey.get();
            if (!candId.equals(found.getCandidateId()) || !req.jobId().equals(found.getJobId())) {
                throw new BizException(40902, "幂等键冲突，请刷新页面后重试");
            }
            return Result.ok("幂等命中：已返回既有投递记录", found);
        }
        if (appRepo.findByCandidateIdAndJobId(candId, req.jobId()).isPresent()) {
            throw new BizException(40902, "您已投递过该职位，请勿重复投递");
        }
        String lockToken = idempotencyGuard.tryAcquireToken(idemKey, Duration.ofSeconds(45));
        if (lockToken == null) {
            throw new BizException(40902, "投递请求处理中，请勿重复提交");
        }

        try {
            // 双重检查，避免并发窗口重复落盘
            Optional<JobApplication> doubleCheck = appRepo.findByIdempotencyKey(idemKey);
            if (doubleCheck.isPresent()) {
                JobApplication found = doubleCheck.get();
                if (!candId.equals(found.getCandidateId()) || !req.jobId().equals(found.getJobId())) {
                    throw new BizException(40902, "幂等键冲突，请刷新页面后重试");
                }
                return Result.ok("幂等命中：已返回既有投递记录", found);
            }
            if (appRepo.findByCandidateIdAndJobId(candId, req.jobId()).isPresent()) {
                throw new BizException(40902, "您已投递过该职位，请勿重复投递");
            }

            // 在幂等检查之后再核对数据，历史成功投递即使职位已下架也可以重放。
            var job = records.job(ctx, req.jobId());
            if (!"OPEN".equals(job.path("status").asText())) {
                throw new BizException(40901, "职位已下线，请刷新后选择其他职位");
            }
            if ((req.companyId() != null && req.companyId() != job.path("companyId").asLong())
                    || (req.recruiterId() != null && req.recruiterId() != job.path("recruiterId").asLong())) {
                throw new BizException(40300, "职位与招聘方信息不一致");
            }
            var resume = records.resume(ctx, req.resumeId());
            if (candId != resume.path("userId").asLong()) throw new BizException(40300, "只能使用自己的简历投递");
            var skillType = objectMapper.getTypeFactory().constructCollectionType(List.class, String.class);
            JobApplication app = new JobApplication();
            app.setJobId(req.jobId());
            app.setJobTitle(job.path("title").asText());
            app.setCompanyId(job.path("companyId").asLong());
            app.setRecruiterId(job.path("recruiterId").asLong());
            app.setCandidateId(candId);
            app.setCandidateName(resume.path("fullName").asText());
            app.setResumeId(req.resumeId());
            app.setStatus(ApplicationStatus.SUBMITTED.name());
            app.setIdempotencyKey(idemKey);
            app.setCreatedAt(LocalDateTime.now());
            app.setUpdatedAt(LocalDateTime.now());
            var verified = new SubmitApplicationRequest(app.getJobId(), app.getJobTitle(), app.getCompanyId(),
                    app.getRecruiterId(), candId, app.getCandidateName(), app.getResumeId(), idemKey,
                    objectMapper.readValue(job.path("skillsJson").asText("[]"), skillType),
                    objectMapper.readValue(resume.path("skillsJson").asText("[]"), skillType),
                    resume.path("rawText").asText(resume.path("summary").asText("")),
                    resume.path("experienceYears").asInt(), job.path("city").asText(),
                    job.path("experienceYears").asText(), job.path("education").asText(),
                    job.path("description").asText() + "\n" + job.path("requirements").asText(),
                    resume.path("city").asText(), resume.path("education").asText());
            JobApplication saved = Objects.requireNonNull(transactions.execute(tx -> {
                JobApplication created = appRepo.save(app);
                recordEvent(created.getId(), "submit-" + created.getId(), null, "SUBMITTED", created.getCandidateName(), "候选人提交投递");
                return created;
            }));

            // 触发 Python AI 人岗匹配（不在 DB 事务内阻塞长 HTTP 请求）
            triggerAiMatching(saved, verified);
            return Result.ok("投递成功，AI 智能匹配已完成或已入队", appRepo.findById(saved.getId()).orElse(saved));
        } finally {
            idempotencyGuard.release(idemKey, lockToken);
        }
    }

    @GetMapping("/api/applications")
    public Result<List<JobApplication>> listAll(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可查看全平台投递记录");
        }
        return Result.ok(appRepo.findAll().stream()
                .sorted(Comparator.comparing(JobApplication::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList());
    }

    @GetMapping("/api/applications/company/{companyId}")
    public Result<List<JobApplication>> listByCompany(@PathVariable Long companyId, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权查看企业投递管道");
        }
        if (ctx.isRecruiter() && (ctx.companyId() == null || !ctx.companyId().equals(companyId))) {
            throw new BizException(40300, "无权查看其他企业的投递记录");
        }
        return Result.ok(appRepo.findByCompanyIdOrderByCreatedAtDesc(companyId));
    }

    @GetMapping("/api/applications/candidate/{candidateId}")
    public Result<List<JobApplication>> listByCandidate(@PathVariable Long candidateId, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin() && !(ctx.isCandidate() && candidateId.equals(ctx.userId()))) {
            throw new BizException(40300, "无权查看他人投递记录");
        }
        return Result.ok(appRepo.findByCandidateIdOrderByCreatedAtDesc(candidateId));
    }

    @GetMapping("/api/applications/resumes/{resumeId}/access")
    public Result<Boolean> resumeAccess(@PathVariable Long resumeId, HttpServletRequest request) {
        var ctx = UserContext.fromRequest(request);
        if (!ctx.isRecruiter() || ctx.companyId() == null) throw new BizException(40300, "未绑定企业");
        return Result.ok(appRepo.existsByCompanyIdAndResumeId(ctx.companyId(), resumeId));
    }

    @GetMapping("/api/applications/{id}")
    public Result<JobApplication> detail(@PathVariable Long id, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        JobApplication app = appRepo.findById(id)
                .orElseThrow(() -> new BizException(40400, "投递记录不存在: " + id));
        if (!ctx.isAdmin() && !(ctx.isCandidate() && app.getCandidateId().equals(ctx.userId()))
                && !(ctx.isRecruiter() && app.getCompanyId().equals(ctx.companyId()))) {
            throw new BizException(40300, "无权查看该投递");
        }
        return Result.ok(app);
    }

    @GetMapping("/api/applications/{id}/logs")
    public Result<List<ApplicationEventLog>> logs(@PathVariable Long id, HttpServletRequest request) {
        detail(id, request);
        return Result.ok(logRepo.findByApplicationIdOrderByCreatedAtAsc(id));
    }

    @PostMapping("/api/applications/{id}/transition")
    @Transactional
    public Result<JobApplication> transition(
            @PathVariable Long id,
            @Valid @RequestBody TransitionRequest req,
            HttpServletRequest request
    ) {
        JobApplication app = appRepo.lockById(id)
                .orElseThrow(() -> new BizException(40400, "投递记录不存在: " + id));
        ApplicationStatus current = ApplicationStatus.valueOf(app.getStatus());
        ApplicationStatus target;
        try {
            target = ApplicationStatus.valueOf(req.targetStatus().trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BizException("未知状态: " + req.targetStatus());
        }

        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            if (ctx.userId() == null || !ctx.userId().equals(app.getCandidateId())) {
                throw new BizException(40300, "无权操作他人投递状态");
            }
            boolean allowedForCandidate =
                    (current == ApplicationStatus.INTERVIEW_INVITED && target == ApplicationStatus.AI_INTERVIEWING)
                    || (current == ApplicationStatus.AI_INTERVIEWING && target == ApplicationStatus.EVALUATED)
                    || (current == ApplicationStatus.OFFER_SENT && (target == ApplicationStatus.HIRED || target == ApplicationStatus.REJECTED));
            if (!allowedForCandidate) {
                throw new BizException(40300, "求职者无权执行状态推进: " + current + " -> " + target);
            }
        } else if (ctx.isRecruiter()) {
            if (ctx.companyId() == null || !ctx.companyId().equals(app.getCompanyId())) {
                throw new BizException(40300, "无权操作其他企业的投递记录");
            }
        }

        // 状态机强约束校验
        ApplicationStatus.assertTransition(current, target);
        if (target == ApplicationStatus.EVALUATED || target == ApplicationStatus.OFFER_SENT
                || target == ApplicationStatus.HIRED || (ctx.isCandidate() && target == ApplicationStatus.REJECTED)) {
            var progress = records.progress(ctx, id);
            boolean matches = switch (target) {
                case EVALUATED -> progress.path("completed").asBoolean();
                case OFFER_SENT -> "SENT".equals(progress.path("offer").asText());
                case HIRED -> "ACCEPTED".equals(progress.path("offer").asText());
                case REJECTED -> "DECLINED".equals(progress.path("offer").asText());
                default -> false;
            };
            if (!matches) throw new BizException(40901, "面试或 Offer 进度与目标状态不符，请刷新后重试");
        }

        String operator = ctx.username() != null ? ctx.username() : "system";
        String safeRemark = truncate(req.remark(), 500);
        app.setStatus(target.name());
        if (safeRemark != null) {
            app.setHrRemark(safeRemark);
        }
        app.setUpdatedAt(LocalDateTime.now());
        JobApplication saved = appRepo.save(app);
        recordEvent(saved.getId(), "trans-" + saved.getId() + "-" + UUID.randomUUID().toString().substring(0, 8),
                current.name(), target.name(), operator, safeRemark);
        return Result.ok("状态推进成功", saved);
    }

    /**
     * Python AI Matching Agent 异步评分回调接口（受 X-Internal-Token 与 eventId 幂等保护）。
     */
    @PostMapping("/internal/applications/{id}/match-callback")
    public Result<JobApplication> matchCallback(
            @PathVariable Long id,
            @RequestHeader(value = UserContext.HEADER_INTERNAL_TOKEN, required = false) String token,
            @Valid @RequestBody MatchCallbackRequest req
    ) throws Exception {
        if (!internalToken.equals(token)) {
            throw new BizException(40300, "非法内部回调凭证");
        }
        if (!Double.isFinite(req.matchScore()) || req.matchScore() < 0.0 || req.matchScore() > 100.0) {
            throw new BizException(40001, "匹配分超出有效范围 [0, 100]");
        }
        return saveMatch(id, req.eventId(), req.matchScore(), req.engine(), req.detail(), "AI 匹配评分回调完成");
    }

    // 只在短事务内加锁。HTTP 和 Kafka 调用返回时，投递可能已被拒绝或已由另一条路径完成评分。
    private Result<JobApplication> saveMatch(Long id, String eventId, double score, String engine,
                                             Map<?, ?> detail, String remark) throws JsonProcessingException {
        String detailJson = detail == null ? null : objectMapper.writeValueAsString(detail);
        return transactions.execute(tx -> {
            JobApplication latest = appRepo.lockById(id)
                    .orElseThrow(() -> new BizException(40400, "投递记录不存在: " + id));
            if (logRepo.existsByEventId(eventId)) {
                return Result.ok("幂等忽略：重复匹配回调事件", latest);
            }
            ApplicationStatus current = ApplicationStatus.valueOf(latest.getStatus());
            if (current != ApplicationStatus.SCREENED && !current.canTransitionTo(ApplicationStatus.SCREENED)) {
                return Result.ok("投递已结束初筛，忽略迟到的匹配结果", latest);
            }
            latest.setMatchScore(score);
            latest.setMatchEngine(engine == null || engine.isBlank() ? "fallback" : truncate(engine, 32));
            latest.setMatchDetailJson(detailJson);
            latest.setStatus(ApplicationStatus.SCREENED.name());
            latest.setUpdatedAt(LocalDateTime.now());
            String operator = "java-local-fallback".equals(engine) ? "java-fallback-matcher" : "ai-matching-agent";
            recordEvent(id, eventId, current.name(), latest.getStatus(), operator, remark + ": " + score);
            return Result.ok("匹配评分已落盘", latest);
        });
    }

    private boolean beginAsyncMatch(Long id) {
        return Boolean.TRUE.equals(transactions.execute(tx -> {
            JobApplication latest = appRepo.lockById(id)
                    .orElseThrow(() -> new BizException(40400, "投递记录不存在: " + id));
            ApplicationStatus current = ApplicationStatus.valueOf(latest.getStatus());
            if (!current.canTransitionTo(ApplicationStatus.MATCHING)) return false;
            latest.setStatus(ApplicationStatus.MATCHING.name());
            latest.setUpdatedAt(LocalDateTime.now());
            recordEvent(id, "kafka-match-" + id, current.name(), latest.getStatus(), "kafka-dispatcher",
                    "开始异步 AI 人岗匹配");
            return true;
        }));
    }

    private void triggerAiMatching(JobApplication app, SubmitApplicationRequest req) throws JsonProcessingException {
        String eventId = "match-" + app.getId();
        Map<String, Object> matchPayload = new LinkedHashMap<>();
        matchPayload.put("applicationId", app.getId());
        matchPayload.put("eventId", eventId);
        matchPayload.put("jobTitle", app.getJobTitle());
        matchPayload.put("jobCity", req.jobCity() != null && !req.jobCity().isBlank() ? req.jobCity() : "北京");
        matchPayload.put("jobExperience", req.jobExperience() != null && !req.jobExperience().isBlank() ? req.jobExperience() : "3-5年");
        matchPayload.put("jobEducation", req.jobEducation() != null && !req.jobEducation().isBlank() ? req.jobEducation() : "本科");
        matchPayload.put("jobDescription", req.jobDescription() != null ? req.jobDescription() : "");
        matchPayload.put("jobSkills", req.jobSkills() != null ? req.jobSkills() : List.of());
        matchPayload.put("candidateName", app.getCandidateName());
        matchPayload.put("candidateCity", req.candidateCity() != null && !req.candidateCity().isBlank() ? req.candidateCity() : "北京");
        matchPayload.put("candidateEducation", req.candidateEducation() != null && !req.candidateEducation().isBlank() ? req.candidateEducation() : "本科");
        matchPayload.put("candidateSkills", req.candidateSkills() != null ? req.candidateSkills() : List.of());
        matchPayload.put("candidateExperienceYears", req.candidateExperienceYears() != null ? req.candidateExperienceYears() : 3);
        matchPayload.put("resumeSummary", req.resumeSummary() != null ? req.resumeSummary() : "");

        if (kafkaEnabled && kafkaTemplate != null) {
            // 先提交 MATCHING 再发送，超时后的同步请求与异步回调共用同一事件 ID。
            if (!beginAsyncMatch(app.getId())) return;
            try {
                kafkaTemplate.send(KafkaTopics.APPLICATION_SUBMITTED, String.valueOf(app.getId()),
                        objectMapper.writeValueAsString(matchPayload)).get(3, TimeUnit.SECONDS);
                return;
            } catch (Exception ex) {
                log.warn("Kafka enqueue failed for appId={}, degrading to sync HTTP match: {}", app.getId(), ex.getMessage());
            }
        }

        Optional<Map<String, Object>> resp = aiClient.post("/api/v1/match/evaluate", matchPayload);
        if (resp.isPresent() && resp.get().get("data") instanceof Map<?, ?> data
                && data.get("overallScore") instanceof Number n && n.doubleValue() >= 0 && n.doubleValue() <= 100) {
            saveMatch(app.getId(), eventId, n.doubleValue(), Objects.toString(resp.get().get("engine"), "fallback"),
                    data, "同步 AI 人岗匹配得分");
            return;
        }

        // Java 本地规则兜底：Python AI 暂不可达时仍确保投递获得初始匹配评估与初筛状态推进
        List<String> jSkills = req.jobSkills() != null ? req.jobSkills() : List.of();
        List<String> cSkills = req.candidateSkills() != null ? req.candidateSkills() : List.of();
        Set<String> cLower = new HashSet<>();
        for (String s : cSkills) {
            if (s != null && !s.isBlank()) cLower.add(s.trim().toLowerCase());
        }
        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String s : jSkills) {
            if (s == null || s.isBlank()) continue;
            if (cLower.contains(s.trim().toLowerCase())) {
                matched.add(s.trim());
            } else {
                missing.add(s.trim());
            }
        }
        double ratio = jSkills.isEmpty() ? 0.7 : Math.min(1.0, (double) matched.size() / jSkills.size());
        double score = Math.round((60.0 + ratio * 34.0) * 10.0) / 10.0;
        String rec = score >= 85 ? "STRONG_RECOMMEND" : (score >= 72 ? "RECOMMEND" : "BORDERLINE");
        Map<String, Object> fallbackDetail = new LinkedHashMap<>();
        fallbackDetail.put("overallScore", score);
        fallbackDetail.put("skillScore", Math.round((50.0 + ratio * 48.0) * 10.0) / 10.0);
        fallbackDetail.put("experienceScore", 82.0);
        fallbackDetail.put("educationScore", 85.0);
        fallbackDetail.put("matchedSkills", matched);
        fallbackDetail.put("missingSkills", missing);
        fallbackDetail.put("strengths", matched.isEmpty()
                ? List.of("具备基础工程背景，建议结合面试进一步评估")
                : List.of("命中核心技能 " + matched.size() + " 项：" + String.join(", ", matched)));
        fallbackDetail.put("gaps", missing.isEmpty()
                ? List.of("核心技能覆盖完整")
                : List.of("待核实技能：" + String.join(", ", missing)));
        fallbackDetail.put("recommendation", rec);
        fallbackDetail.put("summary", "候选人【" + app.getCandidateName() + "】与岗位【" + app.getJobTitle() + "】综合匹配度 " + score + " 分（Java 本地兜底）。");

        saveMatch(app.getId(), eventId, score, "java-local-fallback", fallbackDetail, "本地规则兜底人岗匹配得分");
    }

    private String truncate(String val, int maxLen) {
        if (val == null) return null;
        return val.length() > maxLen ? val.substring(0, maxLen) : val;
    }

    private void recordEvent(Long appId, String eventId, String from, String to, String operator, String remark) {
        if (logRepo.existsByEventId(eventId)) {
            return;
        }
        ApplicationEventLog logEntry = new ApplicationEventLog();
        logEntry.setApplicationId(appId);
        logEntry.setEventId(eventId);
        logEntry.setFromStatus(from);
        logEntry.setToStatus(to);
        logEntry.setOperator(truncate(operator, 64));
        logEntry.setRemark(truncate(remark, 500));
        logEntry.setCreatedAt(LocalDateTime.now());
        logRepo.save(logEntry);
    }
}
