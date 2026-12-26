package com.jobmeet.jobfair.controller;

import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.jobfair.entity.JobFair;
import com.jobmeet.jobfair.entity.JobFairRegistration;
import com.jobmeet.jobfair.repository.JobFairRegistrationRepository;
import com.jobmeet.jobfair.repository.JobFairRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
public class JobFairController {

    private final JobFairRepository fairRepo;
    private final JobFairRegistrationRepository regRepo;

    public JobFairController(JobFairRepository fairRepo, JobFairRegistrationRepository regRepo) {
        this.fairRepo = fairRepo;
        this.regRepo = regRepo;
    }

    public record CreateFairRequest(
            @NotBlank String title,
            @NotBlank String theme,
            @NotBlank String city,
            String mode,
            String startTime,
            String endTime,
            String description,
            String address, String registrationDeadline, Integer companyLimit, Integer candidateLimit, Boolean needAudit
    ) {}

    public record UpdateFairRequest(
            String title,
            String theme,
            String city,
            String mode,
            String startTime,
            String endTime,
            String description,
            String status,
            String address, String registrationDeadline, Integer companyLimit, Integer candidateLimit, Boolean needAudit
    ) {}

    public record RegisterFairRequest(
            @NotBlank String participantType,
            Long participantId,
            @NotBlank String participantName,
            String boothNo
    ) {}

    @GetMapping({"/api/jobfairs", "/api/jobfairs/public"})
    public Result<List<JobFair>> list() {
        return Result.ok(fairRepo.findAll().stream()
                .sorted(java.util.Comparator.comparing(JobFair::getStartTime, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .toList());
    }

    @GetMapping("/api/jobfairs/registration-counts")
    public Result<Map<Long, Map<String, Long>>> registrationCounts() {
        Map<Long, Map<String, Long>> counts = new LinkedHashMap<>();
        for (JobFairRegistration reg : regRepo.findAll()) {
            if ("REJECTED".equals(reg.getReviewStatus())) continue;
            Map<String, Long> bucket = counts.computeIfAbsent(reg.getFairId(), k -> {
                Map<String, Long> m = new LinkedHashMap<>();
                m.put("companyCount", 0L);
                m.put("candidateCount", 0L);
                return m;
            });
            if ("COMPANY".equalsIgnoreCase(reg.getParticipantType())) {
                bucket.put("companyCount", bucket.get("companyCount") + 1);
            } else {
                bucket.put("candidateCount", bucket.get("candidateCount") + 1);
            }
        }
        return Result.ok(counts);
    }

    @GetMapping("/api/jobfairs/my-registrations")
    public Result<List<JobFairRegistration>> myRegistrations(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate() && ctx.userId() != null) {
            return Result.ok(regRepo.findByParticipantTypeAndParticipantId("CANDIDATE", ctx.userId()));
        }
        if (ctx.isRecruiter() && ctx.companyId() != null) {
            return Result.ok(regRepo.findByParticipantTypeAndParticipantId("COMPANY", ctx.companyId()));
        }
        if (ctx.userId() != null) {
            return Result.ok(regRepo.findByParticipantTypeAndParticipantId("CANDIDATE", ctx.userId()));
        }
        return Result.ok(List.of());
    }

    @PostMapping("/api/jobfairs")
    public Result<JobFair> create(@Valid @RequestBody CreateFairRequest req, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可发布招聘会");
        }
        String mode = req.mode() != null && !req.mode().isBlank() ? req.mode().trim().toUpperCase() : "HYBRID";
        if (!List.of("ONLINE", "OFFLINE", "HYBRID").contains(mode)) {
            throw new BizException(40001, "不支持的招聘会形式: " + mode);
        }
        LocalDateTime start = parseDateTimeOrDefault(req.startTime(), LocalDateTime.now().plusDays(3));
        LocalDateTime end = parseDateTimeOrDefault(req.endTime(), start.plusDays(2));
        if (!end.isAfter(start)) {
            throw new BizException(40001, "活动结束时间必须晚于开始时间");
        }
        JobFair fair = new JobFair();
        fair.setTitle(req.title().trim());
        fair.setTheme(req.theme().trim());
        fair.setCity(req.city().trim());
        fair.setMode(mode);
        fair.setStartTime(start);
        fair.setEndTime(end);
        fair.setDescription(req.description());
        updatePolicy(fair, req.address(), req.registrationDeadline(), req.companyLimit(), req.candidateLimit(), req.needAudit());
        fair.setStatus("UPCOMING");
        fair.setCreatedBy(ctx.userId() != null ? ctx.userId() : 3L);
        return Result.ok("招聘会已发布", fairRepo.save(fair));
    }

    @PutMapping("/api/jobfairs/{id}")
    @Transactional
    public Result<JobFair> update(
            @PathVariable Long id,
            @RequestBody UpdateFairRequest req,
            HttpServletRequest request
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可更新招聘会");
        }
        JobFair fair = fairRepo.lockById(id)
                .orElseThrow(() -> new BizException(40400, "招聘会不存在: " + id));
        if (req.title() != null && !req.title().isBlank()) fair.setTitle(req.title().trim());
        if (req.theme() != null && !req.theme().isBlank()) fair.setTheme(req.theme().trim());
        if (req.city() != null && !req.city().isBlank()) fair.setCity(req.city().trim());
        if (req.mode() != null && !req.mode().isBlank()) {
            String mode = req.mode().trim().toUpperCase();
            if (!List.of("ONLINE", "OFFLINE", "HYBRID").contains(mode)) {
                throw new BizException(40001, "不支持的招聘会形式: " + mode);
            }
            fair.setMode(mode);
        }
        if (req.description() != null) fair.setDescription(req.description());
        if (req.startTime() != null && !req.startTime().isBlank()) {
            fair.setStartTime(parseDateTimeOrDefault(req.startTime(), fair.getStartTime()));
        }
        if (req.endTime() != null && !req.endTime().isBlank()) {
            fair.setEndTime(parseDateTimeOrDefault(req.endTime(), fair.getEndTime()));
        }
        if (!fair.getEndTime().isAfter(fair.getStartTime())) {
            throw new BizException(40001, "活动结束时间必须晚于开始时间");
        }
        if (req.status() != null && !req.status().isBlank()) {
            String st = req.status().trim().toUpperCase();
            if (!List.of("UPCOMING", "LIVE", "ENDED").contains(st)) {
                throw new BizException(40001, "不支持的招聘会状态: " + st);
            }
            fair.setStatus(st);
        }
        updatePolicy(fair, req.address(), req.registrationDeadline(), req.companyLimit(), req.candidateLimit(), req.needAudit());
        return Result.ok("招聘会已更新", fairRepo.save(fair));
    }

    private void updatePolicy(JobFair fair, String address, String deadline, Integer companies,
                              Integer candidates, Boolean needAudit) {
        if (address != null) fair.setAddress(address.trim());
        if (deadline != null) fair.setRegistrationDeadline(parseDateTimeOrDefault(deadline, null));
        if (fair.getRegistrationDeadline() != null && fair.getRegistrationDeadline().isAfter(fair.getEndTime())) {
            throw new BizException(40001, "报名截止时间不能晚于活动结束时间");
        }
        if (needAudit != null) fair.setNeedAudit(needAudit);
        if (companies == null && candidates == null) return;
        var registrations = fair.getId() == null ? List.<JobFairRegistration>of() : regRepo.findByFairId(fair.getId());
        if (companies != null) {
            if (companies < 1 || companies > 1000 || companies < occupied(registrations, "COMPANY")) {
                throw new BizException(40001, "企业名额需在 1 至 1000 之间，且不能少于已申请的企业数");
            }
            fair.setCompanyLimit(companies);
        }
        if (candidates != null) {
            if (candidates < 1 || candidates > 100000 || candidates < occupied(registrations, "CANDIDATE")) {
                throw new BizException(40001, "求职者名额需在 1 至 100000 之间，且不能少于已报名人数");
            }
            fair.setCandidateLimit(candidates);
        }
    }

    private long occupied(List<JobFairRegistration> entries, String type) {
        return entries.stream().filter(r -> type.equals(r.getParticipantType()))
                .filter(r -> !"REJECTED".equals(r.getReviewStatus())).count();
    }

    private String nextBooth(List<JobFairRegistration> entries) {
        var booths = new java.util.HashSet<String>();
        entries.forEach(r -> booths.add(r.getBoothNo()));
        int next = 1;
        while (booths.contains("B-" + next)) next++;
        return "B-" + next;
    }

    private LocalDateTime parseDateTimeOrDefault(String raw, LocalDateTime fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String cleaned = raw.trim().replace(" ", "T");
        try {
            if (cleaned.length() == 16) {
                return LocalDateTime.parse(cleaned + ":00", DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            }
            return LocalDateTime.parse(cleaned, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (java.time.format.DateTimeParseException ex) {
            throw new BizException(40001, "活动时间无效，请填写有效日期和时间");
        }
    }

    @GetMapping("/api/jobfairs/{fairId}/registrations")
    public Result<List<JobFairRegistration>> listRegistrations(@PathVariable Long fairId, HttpServletRequest request) {
        if (!UserContext.fromRequest(request).isAdmin()) {
            throw new BizException(40300, "仅平台管理员可以查看招聘会报名名单");
        }
        if (!fairRepo.existsById(fairId)) throw new BizException(40400, "招聘会不存在");
        return Result.ok(regRepo.findByFairId(fairId));
    }

    @PostMapping("/api/jobfairs/{fairId}/register")
    @Transactional
    public Result<JobFairRegistration> register(
            @PathVariable Long fairId,
            @Valid @RequestBody RegisterFairRequest req,
            HttpServletRequest request
    ) {
        JobFair fair = fairRepo.lockById(fairId)
                .orElseThrow(() -> new BizException(40400, "招聘会不存在: " + fairId));
        if (fair.isRegistrationClosed()) {
            throw new BizException(40901, "该招聘会报名已截止");
        }
        UserContext ctx = UserContext.fromRequest(request);
        String pType = req.participantType().trim().toUpperCase();
        if (!List.of("COMPANY", "CANDIDATE").contains(pType)) {
            throw new BizException(40001, "不支持的报名主体类型: " + pType);
        }
        Long pid;
        if (ctx.isCandidate()) {
            if (!"CANDIDATE".equals(pType)) {
                throw new BizException(40300, "求职者只能以个人身份报名招聘会");
            }
            if (req.participantId() != null && ctx.userId() != null && !ctx.userId().equals(req.participantId())) {
                throw new BizException(40300, "无权代他人报名招聘会");
            }
            pid = ctx.userId() != null ? ctx.userId() : req.participantId();
        } else if (ctx.isRecruiter()) {
            if ("COMPANY".equals(pType)) {
                if (ctx.companyId() == null) {
                    throw new BizException(40300, "当前招聘账号未绑定企业");
                }
                if (req.participantId() != null && !ctx.companyId().equals(req.participantId())) {
                    throw new BizException(40300, "无权代其他企业报名招聘会");
                }
                pid = ctx.companyId();
            } else {
                throw new BizException(40300, "招聘方只能以企业身份参展");
            }
        } else {
            pid = req.participantId() != null ? req.participantId() : (ctx.userId() != null ? ctx.userId() : 1L);
        }
        if (pid == null) {
            throw new BizException(40001, "缺少报名主体 ID");
        }

        Optional<JobFairRegistration> existing = regRepo.findByFairIdAndParticipantTypeAndParticipantId(fairId, pType, pid);
        if (existing.isPresent()) {
            return Result.ok("已报名该招聘会", existing.get());
        }

        var entries = regRepo.findByFairId(fairId);
        var limit = "COMPANY".equals(pType) ? fair.getCompanyLimit() : fair.getCandidateLimit();
        if (limit != null && occupied(entries, pType) >= limit) {
            throw new BizException(40901, "该类型报名名额已满");
        }
        JobFairRegistration reg = new JobFairRegistration();
        reg.setFairId(fairId);
        reg.setParticipantType(pType);
        reg.setParticipantId(pid);
        reg.setParticipantName(req.participantName().trim());
        if ("COMPANY".equals(pType) && fair.isNeedAudit()) {
            reg.setReviewStatus("PENDING");
            return Result.ok("已提交参展申请，等待审核", regRepo.save(reg));
        }
        if ("COMPANY".equals(pType)) reg.setBoothNo(nextBooth(entries));
        return Result.ok("报名成功", regRepo.save(reg));
    }

    @PostMapping("/api/jobfairs/{fairId}/registrations/{id}/review")
    @Transactional
    public Result<JobFairRegistration> review(@PathVariable Long fairId, @PathVariable Long id,
            @RequestBody Map<String, String> body, HttpServletRequest request) {
        if (!UserContext.fromRequest(request).isAdmin()) throw new BizException(40300, "仅管理员可审核参展申请");
        String status = body.get("status");
        if (!"APPROVED".equals(status) && !"REJECTED".equals(status)) {
            throw new BizException(40001, "请选择通过或驳回");
        }
        JobFair fair = fairRepo.lockById(fairId).orElseThrow(() -> new BizException(40400, "招聘会不存在"));
        if ("ENDED".equals(fair.getStatus()) || !fair.getEndTime().isAfter(LocalDateTime.now())) {
            throw new BizException(40901, "招聘会已结束");
        }
        var reg = regRepo.findById(id).filter(r -> fairId.equals(r.getFairId()))
                .orElseThrow(() -> new BizException(40400, "未找到参展申请"));
        if (!"PENDING".equals(reg.getReviewStatus())) throw new BizException(40901, "该报名无需审核或已处理");
        if ("APPROVED".equals(status)) reg.setBoothNo(nextBooth(regRepo.findByFairId(fairId)));
        reg.setReviewStatus(status);
        return Result.ok(regRepo.save(reg));
    }
}
