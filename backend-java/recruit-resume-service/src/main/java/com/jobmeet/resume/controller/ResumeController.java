package com.jobmeet.resume.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.ai.PythonAiClient;
import com.jobmeet.common.client.HiringRecords;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.resume.entity.CandidateResume;
import com.jobmeet.resume.repository.CandidateResumeRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@RestController
@RequestMapping("/api/resumes")
public class ResumeController {

    private final CandidateResumeRepository resumeRepository;
    private final ObjectMapper objectMapper;
    private final PythonAiClient aiClient;
    private final HiringRecords records;

    public ResumeController(
            CandidateResumeRepository resumeRepository,
            ObjectMapper objectMapper,
            HiringRecords records,
            @Value("${jobmeet.ai.service-url:http://127.0.0.1:8200}") String aiUrl
    ) {
        this.resumeRepository = resumeRepository;
        this.objectMapper = objectMapper;
        this.records = records;
        this.aiClient = new PythonAiClient(aiUrl, 35000);
    }

    public record SaveResumeRequest(
            Long id,
            @NotBlank String fullName,
            @NotBlank String targetRole,
            @NotBlank String city,
            Integer experienceYears,
            @NotBlank String education,
            Integer expectedSalaryMin,
            Integer expectedSalaryMax,
            List<String> skills,
            String summary,
            String rawText
    ) {}

    @GetMapping
    public Result<List<CandidateResume>> list(@RequestParam(required = false) Long userId, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin() && (!ctx.isCandidate() || ctx.userId() == null || (userId != null && !ctx.userId().equals(userId)))) {
            throw new BizException(40300, "无权查看他人简历列表");
        }
        Long targetUid = userId != null ? userId : (ctx.userId() != null ? ctx.userId() : 2L);
        return Result.ok(resumeRepository.findByUserIdOrderByUpdatedAtDesc(targetUid));
    }

    @GetMapping("/{id}")
    public Result<CandidateResume> detail(@PathVariable Long id, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        CandidateResume resume = resumeRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "简历不存在: " + id));
        boolean owner = ctx.isCandidate() && resume.getUserId().equals(ctx.userId());
        if (!ctx.isAdmin() && !owner && !(ctx.isRecruiter() && ctx.companyId() != null
                && records.submittedToCompany(ctx, id))) {
            throw new BizException(40300, "无权访问他人简历");
        }
        return Result.ok(resume);
    }

    @PostMapping
    public Result<CandidateResume> save(@Valid @RequestBody SaveResumeRequest req, HttpServletRequest request) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isCandidate() || ctx.userId() == null) {
            throw new BizException(40300, "仅求职者可维护自己的简历");
        }
        Long ownerId = ctx.userId();
        int expYears = req.experienceYears() != null ? req.experienceYears() : 0;
        int salaryMin = req.expectedSalaryMin() != null ? req.expectedSalaryMin() : 15;
        int salaryMax = req.expectedSalaryMax() != null ? req.expectedSalaryMax() : 25;
        if (expYears < 0 || expYears > 60) {
            throw new BizException(40001, "工作年限无效");
        }
        if (salaryMin <= 0 || salaryMax < salaryMin) {
            throw new BizException(40001, "期望薪资区间无效");
        }

        CandidateResume entity;
        if (req.id() != null) {
            entity = resumeRepository.findById(req.id())
                    .orElseThrow(() -> new BizException(40400, "简历不存在"));
            if (!ownerId.equals(entity.getUserId())) throw new BizException(40300, "无权修改他人简历");
        } else {
            entity = new CandidateResume();
            entity.setUserId(ownerId);
        }

        String role = truncate(req.targetRole().trim(), 128);
        String rawText = (req.rawText() != null && !req.rawText().isBlank()) ? req.rawText() : req.summary();
        List<String> skills = req.skills() != null ? req.skills() : List.of();
        if (!Objects.equals(entity.getRawText(), rawText) || !Objects.equals(entity.getTargetRole(), role)
                || !Objects.equals(entity.getFullName(), req.fullName().trim())
                || !Objects.equals(entity.getExperienceYears(), expYears)
                || !Objects.equals(entity.getEducation(), req.education().trim())
                || !Objects.equals(entity.getCity(), req.city().trim())
                || !Objects.equals(objectMapper.readTree(Objects.toString(entity.getSkillsJson(), "[]")),
                                  objectMapper.valueToTree(skills))) {
            entity.setAiDiagnosisScore(null);
            entity.setAiDiagnosisJson(null);
        }
        entity.setFullName(truncate(req.fullName().trim(), 64));
        entity.setTargetRole(role);
        entity.setCity(truncate(req.city().trim(), 64));
        entity.setExperienceYears(expYears);
        entity.setEducation(truncate(req.education().trim(), 64));
        entity.setExpectedSalaryMin(salaryMin);
        entity.setExpectedSalaryMax(salaryMax);
        entity.setSkillsJson(objectMapper.writeValueAsString(skills));
        entity.setSummary(req.summary());
        entity.setRawText(rawText);
        entity.setUpdatedAt(LocalDateTime.now());
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(LocalDateTime.now());
        }
        return Result.ok("简历已保存", resumeRepository.save(entity));
    }

    public record JobContext(@NotBlank @Size(max = 128) String targetRole,
                             @NotBlank @Size(max = 4000) String jobDescription) {}

    @PostMapping("/{id}/ai-diagnose")
    public Result<Map<String, Object>> diagnose(@PathVariable Long id,
            @Valid @RequestBody(required = false) JobContext job, HttpServletRequest request) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        CandidateResume resume = resumeRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "简历不存在: " + id));
        if (!ctx.isAdmin() && (!ctx.isCandidate() || !resume.getUserId().equals(ctx.userId()))) {
            throw new BizException(40300, "无权诊断他人简历");
        }
        String structuredPrefix = resume.getFullName() + " | " + resume.getExperienceYears() + "年经验 | "
                + resume.getCity() + " | " + resume.getEducation()
                + (resume.getSkillsJson() != null && !resume.getSkillsJson().isBlank() ? " | 技能: " + resume.getSkillsJson() : "");
        String raw = resume.getRawText() != null ? resume.getRawText().trim() : "";
        String content;
        if (raw.length() >= 5) {
            content = structuredPrefix + "\n" + raw;
        } else {
            content = structuredPrefix + " " + (resume.getSummary() != null ? resume.getSummary() : "");
        }

        Optional<Map<String, Object>> aiResp = aiClient.post("/api/v1/resume/parse", Map.of(
                "rawText", content,
                "targetRole", job == null ? resume.getTargetRole() : job.targetRole(),
                "jobDescription", job == null ? "" : job.jobDescription()
        ));

        if (aiResp.isPresent() && aiResp.get().get("data") instanceof Map<?, ?> data
                && data.get("diagnosis") instanceof Map<?, ?> diag && diag.get("score") instanceof Number score) {
            // 岗位专属建议只返回给当前会话，避免污染简历通用诊断。
            if (job == null && resumeRepository.saveDiagnosis(id, resume.getUpdatedAt(),
                    score.intValue(), objectMapper.writeValueAsString(diag)) != 1) {
                throw new BizException(40901, "诊断期间简历已更新，请刷新后重新诊断");
            }
            return Result.ok(aiResp.get());
        }
        throw new BizException(50301, "简历诊断服务暂不可用，请稍后重试");
    }

    private String truncate(String val, int maxLen) {
        if (val == null) return null;
        return val.length() > maxLen ? val.substring(0, maxLen) : val;
    }
}
