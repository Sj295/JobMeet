package com.jobmeet.resume.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.ai.PythonAiClient;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.resume.entity.CandidateResume;
import com.jobmeet.resume.repository.CandidateResumeRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/resumes")
public class ResumeController {

    private final CandidateResumeRepository resumeRepository;
    private final ObjectMapper objectMapper;
    private final PythonAiClient aiClient;

    public ResumeController(
            CandidateResumeRepository resumeRepository,
            ObjectMapper objectMapper,
            @Value("${jobmeet.ai.service-url:http://127.0.0.1:8200}") String aiUrl
    ) {
        this.resumeRepository = resumeRepository;
        this.objectMapper = objectMapper;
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
        if (ctx.isCandidate() && ctx.userId() != null && userId != null && !ctx.userId().equals(userId)) {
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
        if (ctx.isCandidate() && ctx.userId() != null && !ctx.userId().equals(resume.getUserId())) {
            throw new BizException(40300, "无权访问他人简历");
        }
        return Result.ok(resume);
    }

    @PostMapping
    public Result<CandidateResume> save(@Valid @RequestBody SaveResumeRequest req, HttpServletRequest request) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        Long ownerId = ctx.userId() != null ? ctx.userId() : 2L;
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
            Optional<CandidateResume> existingOpt = resumeRepository.findById(req.id());
            if (existingOpt.isPresent()) {
                entity = existingOpt.get();
                if (ctx.userId() != null && !ctx.isAdmin() && !ctx.userId().equals(entity.getUserId())) {
                    throw new BizException(40300, "无权修改他人简历");
                }
            } else {
                entity = new CandidateResume();
                entity.setUserId(ownerId);
            }
        } else {
            entity = new CandidateResume();
            entity.setUserId(ownerId);
        }

        entity.setFullName(truncate(req.fullName().trim(), 64));
        entity.setTargetRole(truncate(req.targetRole().trim(), 128));
        entity.setCity(truncate(req.city().trim(), 64));
        entity.setExperienceYears(expYears);
        entity.setEducation(truncate(req.education().trim(), 64));
        entity.setExpectedSalaryMin(salaryMin);
        entity.setExpectedSalaryMax(salaryMax);
        entity.setSkillsJson(objectMapper.writeValueAsString(req.skills() != null ? req.skills() : List.of()));
        entity.setSummary(req.summary());
        entity.setRawText((req.rawText() != null && !req.rawText().isBlank()) ? req.rawText() : req.summary());
        entity.setUpdatedAt(LocalDateTime.now());
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(LocalDateTime.now());
        }
        return Result.ok("简历已保存", resumeRepository.save(entity));
    }

    /**
     * 调用 Python 智能体 3（简历解析与诊断 Agent），持久化诊断评分与改进建议。
     */
    @PostMapping("/{id}/ai-diagnose")
    public Result<Map<String, Object>> diagnose(@PathVariable Long id, HttpServletRequest request) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        CandidateResume resume = resumeRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "简历不存在: " + id));
        if (ctx.isCandidate() && ctx.userId() != null && !ctx.userId().equals(resume.getUserId())) {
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
                "targetRole", resume.getTargetRole()
        ));

        if (aiResp.isPresent() && aiResp.get().get("data") instanceof Map<?, ?> data
                && data.get("diagnosis") instanceof Map<?, ?> diag) {
            if (diag.get("score") instanceof Number score) {
                resume.setAiDiagnosisScore(score.intValue());
            }
            resume.setAiDiagnosisJson(objectMapper.writeValueAsString(diag));
            resume.setUpdatedAt(LocalDateTime.now());
            resumeRepository.save(resume);
            return Result.ok(aiResp.get());
        }

        // Java 本地兜底
        Map<String, Object> fallbackDiag = Map.of(
                "score", 78,
                "strengths", List.of("基本信息完整，具备岗位方向定位"),
                "issues", List.of("AI 服务暂未连接，当前展示 Java 本地规则诊断"),
                "suggestions", List.of("请按 STAR 法则补充项目量化指标与核心技术栈")
        );
        resume.setAiDiagnosisScore(78);
        resume.setAiDiagnosisJson(objectMapper.writeValueAsString(fallbackDiag));
        resume.setUpdatedAt(LocalDateTime.now());
        resumeRepository.save(resume);
        return Result.ok(Map.of("engine", "java-local-fallback", "degraded", true, "data", Map.of("diagnosis", fallbackDiag)));
    }

    private String truncate(String val, int maxLen) {
        if (val == null) return null;
        return val.length() > maxLen ? val.substring(0, maxLen) : val;
    }
}
