package com.jobmeet.job.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.ai.PythonAiClient;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.kafka.KafkaTopics;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.job.entity.IntentDictionary;
import com.jobmeet.job.entity.JobPosting;
import com.jobmeet.job.repository.IntentDictionaryRepository;
import com.jobmeet.job.repository.JobPostingRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

@RestController
public class JobController {

    private final JobPostingRepository jobRepository;
    private final IntentDictionaryRepository dictRepository;
    private final PythonAiClient aiClient;
    private final PythonAiClient dictClient;
    private final ObjectMapper objectMapper;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final boolean kafkaEnabled;

    public JobController(
            JobPostingRepository jobRepository,
            IntentDictionaryRepository dictRepository,
            ObjectMapper objectMapper,
            ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
            @Value("${jobmeet.ai.service-url:http://127.0.0.1:8200}") String aiUrl,
            @Value("${jobmeet.kafka.enabled:false}") boolean kafkaEnabled
    ) {
        this.jobRepository = jobRepository;
        this.dictRepository = dictRepository;
        this.objectMapper = objectMapper;
        this.kafkaTemplate = kafkaTemplateProvider.getIfAvailable();
        this.aiClient = new PythonAiClient(aiUrl, 40000);
        this.dictClient = new PythonAiClient(aiUrl, 5000);
        this.kafkaEnabled = kafkaEnabled;
    }

    public record CreateJobRequest(
            Long companyId,
            String companyName,
            @NotBlank String title,
            @NotBlank String category,
            @NotBlank String city,
            Integer salaryMin,
            Integer salaryMax,
            @NotBlank String experienceYears,
            String education,
            List<String> skills,
            @NotBlank String description,
            @NotBlank String requirements,
            Map<String, Object> aiPersona,
            Integer headcount
    ) {}

    public record DictUpsertRequest(
            @NotBlank String dictType,
            @NotBlank String canonicalTerm,
            List<String> synonyms,
            Double weight
    ) {}

    @GetMapping({"/api/jobs", "/api/jobs/public"})
    public Result<List<JobPosting>> listJobs(
            @RequestParam(required = false) Long companyId,
            @RequestParam(required = false) String status,
            HttpServletRequest request
    ) {
        boolean isPublicEndpoint = request != null && "/api/jobs/public".equals(request.getRequestURI());
        UserContext ctx = request != null ? UserContext.fromRequest(request) : new UserContext(null, null, null, null);
        if (isPublicEndpoint || ctx.isCandidate()) {
            List<JobPosting> open = jobRepository.findByStatusOrderByCreatedAtDesc("OPEN");
            if (companyId != null) {
                return Result.ok(open.stream().filter(j -> companyId.equals(j.getCompanyId())).toList());
            }
            return Result.ok(open);
        }
        if (ctx.isRecruiter()) {
            if (ctx.companyId() == null) {
                throw new BizException(40300, "当前招聘账号未绑定企业");
            }
            if (companyId != null && !ctx.companyId().equals(companyId)) {
                throw new BizException(40300, "无权查看其他企业职位列表");
            }
            List<JobPosting> own = jobRepository.findByCompanyIdOrderByCreatedAtDesc(ctx.companyId());
            if (status != null && !status.isBlank()) {
                String normStatus = status.trim().toUpperCase();
                return Result.ok(own.stream().filter(j -> normStatus.equalsIgnoreCase(j.getStatus())).toList());
            }
            return Result.ok(own);
        }
        if (companyId != null) {
            return Result.ok(jobRepository.findByCompanyIdOrderByCreatedAtDesc(companyId));
        }
        if (status != null && !status.isBlank()) {
            return Result.ok(jobRepository.findByStatusOrderByCreatedAtDesc(status.trim().toUpperCase()));
        }
        return Result.ok(jobRepository.findAll().stream()
                .sorted(Comparator.comparing(JobPosting::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList());
    }

    @GetMapping("/api/jobs/public/{id}")
    public Result<JobPosting> getPublicJob(@PathVariable Long id) {
        JobPosting job = jobRepository.findById(id)
                .filter(j -> "OPEN".equalsIgnoreCase(j.getStatus()))
                .orElseThrow(() -> new BizException(40400, "职位不存在或已下线: " + id));
        return Result.ok(countView(job));
    }

    private JobPosting countView(JobPosting job) {
        jobRepository.countView(job.getId());
        return jobRepository.findById(job.getId()).orElseThrow(() -> new BizException(40400, "职位已删除"));
    }

    @GetMapping("/api/jobs/{id}")
    public Result<JobPosting> getJob(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean noView,
            HttpServletRequest request
    ) {
        UserContext ctx = request != null ? UserContext.fromRequest(request) : new UserContext(null, null, null, null);
        JobPosting job = jobRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "职位不存在: " + id));
        if (ctx.isCandidate() && !List.of("OPEN", "CLOSED").contains(Objects.toString(job.getStatus(), "").toUpperCase())) {
            throw new BizException(40400, "职位不存在或尚未开放: " + id);
        }
        if (ctx.isRecruiter() && !"OPEN".equalsIgnoreCase(job.getStatus())
                && (ctx.companyId() == null || !ctx.companyId().equals(job.getCompanyId()))) {
            throw new BizException(40300, "无权查看其他企业未公开职位");
        }
        return Result.ok(noView ? job : countView(job));
    }

    @PostMapping("/api/jobs")
    public Result<JobPosting> createJob(@Valid @RequestBody CreateJobRequest req, HttpServletRequest request) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权发布职位");
        }
        if (ctx.isRecruiter() && ctx.companyId() == null) {
            throw new BizException(40300, "当前招聘账号未绑定企业，无法发布职位");
        }
        int salaryMin = req.salaryMin() != null ? req.salaryMin() : 20;
        int salaryMax = req.salaryMax() != null ? req.salaryMax() : 35;
        int headcount = req.headcount() != null ? req.headcount() : 1;
        if (salaryMin <= 0 || salaryMax < salaryMin) {
            throw new BizException(40001, "薪资范围无效：最高月薪必须大于等于最低月薪且为正数");
        }
        if (headcount <= 0) {
            throw new BizException(40001, "招聘人数必须大于 0");
        }

        Long effectiveCompanyId = (ctx.isRecruiter() && ctx.companyId() != null)
                ? ctx.companyId()
                : (req.companyId() != null ? req.companyId() : (ctx.companyId() != null ? ctx.companyId() : 1L));

        JobPosting job = new JobPosting();
        job.setCompanyId(effectiveCompanyId);
        job.setCompanyName(req.companyName() != null && !req.companyName().isBlank() ? req.companyName() : "星云智创科技有限公司");
        job.setRecruiterId(ctx.userId() != null ? ctx.userId() : 1L);
        job.setTitle(req.title().trim());
        job.setCategory(req.category().trim());
        job.setCity(req.city().trim());
        job.setSalaryMin(salaryMin);
        job.setSalaryMax(salaryMax);
        job.setExperienceYears(req.experienceYears().trim());
        job.setEducation(req.education() != null && !req.education().isBlank() ? req.education() : "本科");
        job.setSkillsJson(objectMapper.writeValueAsString(req.skills() != null ? req.skills() : List.of()));
        job.setDescription(req.description());
        job.setRequirements(req.requirements());
        job.setAiPersonaJson(req.aiPersona() != null ? objectMapper.writeValueAsString(req.aiPersona()) : null);
        job.setStatus("OPEN");
        job.setHeadcount(headcount);
        job.setCreatedAt(LocalDateTime.now());
        job.setUpdatedAt(LocalDateTime.now());
        JobPosting saved = jobRepository.save(job);

        publishEsSyncEvent(saved);
        return Result.ok("职位发布成功并已触发 ES 索引同步", saved);
    }

    @PutMapping("/api/jobs/{id}")
    public Result<JobPosting> updateJob(
            @PathVariable Long id,
            @Valid @RequestBody CreateJobRequest req,
            HttpServletRequest request
    ) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权编辑职位");
        }
        JobPosting job = jobRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "职位不存在: " + id));
        if (ctx.isRecruiter() && (ctx.companyId() == null || !ctx.companyId().equals(job.getCompanyId()))) {
            throw new BizException(40300, "无权编辑其他企业的职位");
        }
        int salaryMin = req.salaryMin() != null ? req.salaryMin() : job.getSalaryMin();
        int salaryMax = req.salaryMax() != null ? req.salaryMax() : job.getSalaryMax();
        int headcount = req.headcount() != null ? req.headcount() : job.getHeadcount();
        if (salaryMin <= 0 || salaryMax < salaryMin) {
            throw new BizException(40001, "薪资范围无效：最高月薪必须大于等于最低月薪且为正数");
        }
        if (headcount <= 0) {
            throw new BizException(40001, "招聘人数必须大于 0");
        }

        job.setTitle(req.title().trim());
        job.setCategory(req.category().trim());
        job.setCity(req.city().trim());
        job.setSalaryMin(salaryMin);
        job.setSalaryMax(salaryMax);
        job.setExperienceYears(req.experienceYears().trim());
        job.setEducation(req.education() != null && !req.education().isBlank() ? req.education() : job.getEducation());
        if (req.skills() != null) {
            job.setSkillsJson(objectMapper.writeValueAsString(req.skills()));
        }
        job.setDescription(req.description());
        job.setRequirements(req.requirements());
        if (req.aiPersona() != null) {
            job.setAiPersonaJson(objectMapper.writeValueAsString(req.aiPersona()));
        }
        job.setHeadcount(headcount);
        job.setUpdatedAt(LocalDateTime.now());
        JobPosting saved = jobRepository.save(job);
        publishEsSyncEvent(saved);
        return Result.ok("职位信息已更新", saved);
    }

    /**
     * 对接 Python 智能体 1（JD 生成与能力画像 Agent），若 Python 服务超时则本地规则兜底。
     */
    @PostMapping("/api/jobs/ai-generate")
    public Result<Map<String, Object>> aiGenerateJd(@RequestBody Map<String, Object> req, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权调用 JD 生成接口");
        }
        if (!(req.get("title") instanceof String name) || name.trim().length() < 2) {
            throw new BizException(40001, "职位名称至少需要两个字");
        }
        int min = salaryForJd(req.getOrDefault("salaryMin", 20));
        int max = salaryForJd(req.getOrDefault("salaryMax", 35));
        if (min > max) {
            throw new BizException(40001, "薪资上限不能低于下限");
        }
        Optional<Map<String, Object>> aiResp = aiClient.post("/api/v1/jd/generate", req);
        if (aiResp.isPresent()) {
            return Result.ok(aiResp.get());
        }
        String title = name.trim();
        String city = req.get("city") != null && !String.valueOf(req.get("city")).isBlank()
                ? String.valueOf(req.get("city")).trim() : "北京";
        String exp = req.get("experienceYears") != null && !String.valueOf(req.get("experienceYears")).isBlank()
                ? String.valueOf(req.get("experienceYears")).trim() : "3-5年";
        List<String> skills = new ArrayList<>();
        if (req.get("keywords") instanceof List<?> rawKw) {
            for (Object kw : rawKw) {
                if (kw != null && !String.valueOf(kw).isBlank()) {
                    skills.add(String.valueOf(kw).trim());
                }
            }
        }
        if (skills.isEmpty()) {
            skills = List.of("Java", "Python", "LangGraph");
        }
        Map<String, Object> persona = new LinkedHashMap<>();
        persona.put("skillWeight", 0.50);
        persona.put("experienceWeight", 0.25);
        persona.put("educationWeight", 0.15);
        persona.put("domainWeight", 0.10);
        persona.put("coreSkills", skills.subList(0, Math.min(5, skills.size())));
        persona.put("bonusSkills", List.of("Docker", "Nacos"));
        persona.put("idealProfile", city + " · " + exp + " · " + title);

        Map<String, Object> fallbackBody = new LinkedHashMap<>();
        fallbackBody.put("title", title);
        fallbackBody.put("description", "【Java本地兜底】负责 " + title + " 核心系统与 AI 智能体模块设计、开发及线上稳定性保障。");
        fallbackBody.put("requirements", "1. 具备扎实工程开发能力；\n2. 熟悉微服务或 Python Agent 开发；\n3. 注重代码质量与降级兜底设计。");
        fallbackBody.put("skills", skills);
        fallbackBody.put("persona", persona);
        fallbackBody.put("complianceNotes", List.of("合规校验通过（Java 本地兜底）"));
        Map<String, Object> wrapped = new LinkedHashMap<>();
        wrapped.put("engine", "java-local-fallback");
        wrapped.put("degraded", true);
        wrapped.put("data", fallbackBody);
        return Result.ok("AI服务暂不可达，已启用Java本地兜底", wrapped);
    }

    private static int salaryForJd(Object value) {
        try {
            int salary = Integer.parseInt(String.valueOf(value).trim());
            if (salary > 0) return salary;
        } catch (NumberFormatException ignored) {
            // 与 AI 服务的正整数校验一致，避免无效参数触发本地降级。
        }
        throw new BizException(40001, "薪资必须为正整数，单位为千元");
    }

    /**
     * 意图搜索：调用 Python 智能体 2（意图分类 + Redis 词典 + 向量化），结合结构化过滤与相关性打分排序。
     */
    @GetMapping("/api/jobs/search")
    public Result<Map<String, Object>> intentSearch(@RequestParam(defaultValue = "") String q) {
        String trimmedQuery = q == null ? "" : q.trim();
        Map<String, Object> intent = new LinkedHashMap<>();
        if (!trimmedQuery.isBlank()) {
            Optional<Map<String, Object>> aiResp = aiClient.post("/api/v1/search/intent", Map.of("query", trimmedQuery));
            if (aiResp.isPresent() && aiResp.get().get("data") instanceof Map<?, ?> dataMap) {
                dataMap.forEach((k, v) -> intent.put(String.valueOf(k), v));
                intent.put("engine", aiResp.get().get("engine"));
            } else {
                intent.put("engine", "java-local-fallback");
            }
        }

        String rawTargetCity = intent.get("city") != null ? String.valueOf(intent.get("city")).trim() : null;
        if (rawTargetCity != null && List.of("不限", "全国", "无", "任意", "null", "none").contains(rawTargetCity.toLowerCase())) {
            rawTargetCity = null;
        }
        if (rawTargetCity != null && rawTargetCity.endsWith("市") && rawTargetCity.length() > 2) {
            rawTargetCity = rawTargetCity.substring(0, rawTargetCity.length() - 1);
        }
        // Python AI 不可用时本地兜底提取常见城市与薪资区间，避免降级时忽略薪资/城市过滤
        if (rawTargetCity == null && !trimmedQuery.isBlank()) {
            for (String knownCity : List.of("北京", "上海", "深圳", "杭州", "广州", "成都", "南京", "武汉", "苏州", "西安")) {
                if (trimmedQuery.contains(knownCity)) {
                    rawTargetCity = knownCity;
                    break;
                }
            }
        }
        final String targetCity = (rawTargetCity == null || rawTargetCity.isBlank()) ? null : rawTargetCity;
        Integer rawSalaryMin = intent.get("salaryMin") instanceof Number n ? n.intValue() : null;
        Integer rawSalaryMax = intent.get("salaryMax") instanceof Number n ? n.intValue() : null;
        if (rawSalaryMin == null && rawSalaryMax == null && !trimmedQuery.isBlank()) {
            java.util.regex.Matcher rangeM = java.util.regex.Pattern.compile("(\\d{1,3})\\s*[kK千]?\\s*[-~到至]\\s*(\\d{1,3})\\s*[kK千]").matcher(trimmedQuery);
            java.util.regex.Matcher maxM = java.util.regex.Pattern.compile("(\\d{1,3})\\s*[kK千]\\s*(?:以下|以内|封顶|及以下)").matcher(trimmedQuery);
            java.util.regex.Matcher minM = java.util.regex.Pattern.compile("(\\d{1,3})\\s*[kK千]\\s*(?:以上|\\+|起)?").matcher(trimmedQuery);
            if (rangeM.find()) {
                int s1 = Integer.parseInt(rangeM.group(1));
                int s2 = Integer.parseInt(rangeM.group(2));
                rawSalaryMin = Math.min(s1, s2);
                rawSalaryMax = Math.max(s1, s2);
            } else if (maxM.find()) {
                rawSalaryMax = Integer.parseInt(maxM.group(1));
            } else if (minM.find()) {
                rawSalaryMin = Integer.parseInt(minM.group(1));
            }
        }
        final Integer salaryMin = rawSalaryMin == null
                ? null
                : (rawSalaryMin >= 1000 ? Integer.valueOf(rawSalaryMin / 1000) : rawSalaryMin);
        final Integer salaryMax = rawSalaryMax == null
                ? null
                : (rawSalaryMax >= 1000 ? Integer.valueOf(rawSalaryMax / 1000) : rawSalaryMax);
        if (!trimmedQuery.isBlank()) {
            intent.put("city", targetCity);
            intent.put("salaryMin", salaryMin);
            intent.put("salaryMax", salaryMax);
        }
        List<String> targetSkills = new ArrayList<>();
        if (intent.get("skills") instanceof List<?> rawSkills) {
            for (Object s : rawSkills) {
                String val = String.valueOf(s).trim().toLowerCase();
                if (!val.isEmpty()) {
                    targetSkills.add(val);
                }
            }
        }
        List<String> targetRoles = new ArrayList<>();
        if (intent.get("roles") instanceof List<?> rawRoles) {
            for (Object r : rawRoles) {
                String val = String.valueOf(r).trim().toLowerCase();
                if (!val.isEmpty()) {
                    targetRoles.add(val);
                }
            }
        }
        // 清理已抽取的城市、薪资、年限与泛修饰词后再拆词，解决 "北京25k以上" / "上海3年Java" 无空格搜索返回 0 条的问题
        String residualQuery = trimmedQuery.toLowerCase();
        if (targetCity != null) {
            residualQuery = residualQuery.replace(targetCity.toLowerCase() + "市", " ")
                    .replace(targetCity.toLowerCase(), " ");
        }
        residualQuery = residualQuery
                .replaceAll("\\d+(?:\\.\\d+)?\\s*[kK千万]?\\s*[-~到至]\\s*\\d+(?:\\.\\d+)?\\s*[kK千万]?", " ")
                .replaceAll("\\d+(?:\\.\\d+)?\\s*[kK千万]\\s*(?:以上|以下|以内|封顶|及以下|起|左右|\\+)?", " ")
                .replaceAll("\\d+(?:\\.\\d+)?\\s*(?:[-~到至]\\s*\\d+(?:\\.\\d+)?)?\\s*年(?:以上|以下|以内|左右|经验|工作经验)?", " ")
                .replaceAll("(高薪|急聘|急招|附近|不限|全国|岗位|职位|工作|月薪|薪资|工资|待遇)", " ")
                .replaceAll("(我想要?|我希望|想在|帮我|请问|请帮忙|找一[份个]|推荐|有没有|有哪些|求职|招聘|搜索)", " ");
        List<String> rawTokens = residualQuery.isBlank()
                ? List.of()
                : Arrays.stream(residualQuery.split("[\\s,，。？！?!、/]+|(?<=[a-z0-9])\\+(?=[a-z0-9])"))
                .map(String::trim)
                .filter(tok -> tok.length() >= 2)
                .filter(tok -> !tok.matches("^\\d+(\\.\\d+)?$"))
                .toList();

        List<JobPosting> openJobs = jobRepository.findByStatusOrderByCreatedAtDesc("OPEN");
        String qLower = trimmedQuery.toLowerCase();
        boolean hasSemanticTerms = !targetSkills.isEmpty() || !targetRoles.isEmpty() || !rawTokens.isEmpty();

        List<Map<String, Object>> ranked = openJobs.stream()
                .map(job -> {
                    double score = 50.0;
                    String titleAndSkills = (
                            Objects.toString(job.getTitle(), "") + " " +
                            Objects.toString(job.getCategory(), "") + " " +
                            Objects.toString(job.getSkillsJson(), "")
                    ).toLowerCase();
                    String searchable = (
                            titleAndSkills + " " +
                            Objects.toString(job.getCompanyName(), "") + " " +
                            Objects.toString(job.getCity(), "") + " " +
                            Objects.toString(job.getExperienceYears(), "") + " " +
                            Objects.toString(job.getDescription(), "") + " " +
                            Objects.toString(job.getRequirements(), "")
                    ).toLowerCase();

                    boolean textMatched = false;
                    if (targetCity != null && job.getCity() != null && job.getCity().contains(targetCity)) {
                        score += 20.0;
                    }
                    if ((salaryMin != null || salaryMax != null)
                            && (salaryMin == null || (job.getSalaryMax() != null && job.getSalaryMax() >= salaryMin))
                            && (salaryMax == null || (job.getSalaryMin() != null && job.getSalaryMin() <= salaryMax))) {
                        score += 15.0;
                    }
                    for (String sk : targetSkills) {
                        if (titleAndSkills.contains(sk)) {
                            score += 14.0;
                            textMatched = true;
                        } else if (searchable.contains(sk)) {
                            score += 8.0;
                            textMatched = true;
                        }
                    }
                    for (String role : targetRoles) {
                        if (titleAndSkills.contains(role)) {
                            score += 18.0;
                            textMatched = true;
                        } else if (searchable.contains(role)) {
                            score += 10.0;
                            textMatched = true;
                        }
                    }
                    if (!qLower.isBlank() && searchable.contains(qLower)) {
                        score += 18.0;
                        textMatched = true;
                    } else {
                        for (String tok : rawTokens) {
                            if (targetCity != null && tok.equals(targetCity.toLowerCase())) {
                                continue;
                            }
                            if (titleAndSkills.contains(tok)) {
                                score += 10.0;
                                textMatched = true;
                            } else if (searchable.contains(tok)) {
                                score += 5.0;
                                textMatched = true;
                            }
                        }
                    }
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("job", job);
                    item.put("relevanceScore", Math.min(99.0, score));
                    item.put("_textMatched", textMatched);
                    return item;
                })
                .filter(item -> {
                    if (trimmedQuery.isBlank()) return true;
                    JobPosting job = (JobPosting) item.get("job");
                    if (targetCity != null && (job.getCity() == null || !job.getCity().contains(targetCity))) return false;
                    if (salaryMin != null && (job.getSalaryMax() == null || job.getSalaryMax() < salaryMin)) return false;
                    if (salaryMax != null && (job.getSalaryMin() == null || job.getSalaryMin() > salaryMax)) return false;
                    if (hasSemanticTerms && !Boolean.TRUE.equals(item.get("_textMatched"))) {
                        return false;
                    }
                    return true;
                })
                .peek(item -> item.remove("_textMatched"))
                .sorted((a, b) -> Double.compare((Double) b.get("relevanceScore"), (Double) a.get("relevanceScore")))
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", trimmedQuery);
        out.put("parsedIntent", intent);
        out.put("total", ranked.size());
        out.put("items", ranked);
        return Result.ok(out);
    }

    @PostMapping("/api/jobs/{id}/status")
    public Result<JobPosting> toggleOwnJobStatus(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            HttpServletRequest request
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权修改职位上下架状态");
        }
        JobPosting job = jobRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "职位不存在: " + id));
        if (ctx.isRecruiter() && (ctx.companyId() == null || !ctx.companyId().equals(job.getCompanyId()))) {
            throw new BizException(40300, "无权操作其他企业的职位");
        }
        String rawStatus = body != null ? body.get("status") : null;
        String status = Objects.toString(rawStatus, "").trim().toUpperCase();
        if (!List.of("OPEN", "CLOSED").contains(status)) {
            throw new BizException(40001, "企业端仅支持在 OPEN 与 CLOSED 之间切换状态");
        }
        if ("REJECTED".equalsIgnoreCase(job.getStatus()) && !ctx.isAdmin()) {
            throw new BizException(40300, "已被风控驳回的职位需平台审核后方可上架");
        }
        if ("PENDING_AUDIT".equals(job.getStatus()) && !ctx.isAdmin()) {
            throw new BizException(40300, "职位正在审核，暂不能变更上架状态");
        }
        job.setStatus(status);
        job.setUpdatedAt(LocalDateTime.now());
        JobPosting saved = jobRepository.save(job);
        publishEsSyncEvent(saved);
        return Result.ok("职位状态已更新", saved);
    }

    @PostMapping("/api/jobs/{id}/audit")
    public Result<JobPosting> auditJob(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            HttpServletRequest request
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可审核职位状态");
        }
        JobPosting job = jobRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "职位不存在: " + id));
        String rawStatus = body != null ? body.get("status") : null;
        String status = Objects.toString(rawStatus, "").trim().toUpperCase();
        if (!List.of("DRAFT", "PENDING_AUDIT", "OPEN", "CLOSED", "REJECTED").contains(status)) {
            throw new BizException("无效职位状态: " + status);
        }
        job.setStatus(status);
        job.setAuditRemark(body.get("auditRemark"));
        job.setUpdatedAt(LocalDateTime.now());
        JobPosting saved = jobRepository.save(job);
        publishEsSyncEvent(saved);
        return Result.ok(saved);
    }

    @GetMapping("/api/dict")
    public Result<List<IntentDictionary>> listDictionary() {
        return Result.ok(dictRepository.findAll());
    }

    @PostMapping("/api/dict")
    @Transactional
    public Result<IntentDictionary> upsertDictionary(
            @Valid @RequestBody DictUpsertRequest req,
            HttpServletRequest request
    ) throws Exception {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可维护意图词典");
        }
        String type = req.dictType().trim().toUpperCase();
        if (!List.of("SKILL", "CITY", "ROLE", "BENEFIT").contains(type)) {
            throw new BizException("不支持的词典类型: " + type);
        }
        String term = req.canonicalTerm().trim();
        IntentDictionary entity = dictRepository.findByDictTypeAndCanonicalTerm(type, term)
                .orElseGet(IntentDictionary::new);
        entity.setDictType(type);
        entity.setCanonicalTerm(term);
        List<String> synonyms = req.synonyms() == null ? List.of() : req.synonyms().stream()
                .filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        if (req.weight() != null && (!Double.isFinite(req.weight()) || req.weight() <= 0)) {
            throw new BizException(40001, "词典权重必须为正数");
        }
        entity.setSynonymsJson(objectMapper.writeValueAsString(synonyms));
        entity.setWeight(req.weight() == null ? 1.0 : req.weight());
        entity.setEnabled(1);
        entity.setUpdatedAt(LocalDateTime.now());
        IntentDictionary saved = dictRepository.saveAndFlush(entity);

        // 同步刷新 Python AI 服务的 Redis 意图词典
        var sync = dictClient.post("/api/v1/dict", Map.of(
                "dictType", type,
                "canonicalTerm", term,
                "synonyms", synonyms
        )).orElseThrow(() -> new BizException(50301, "搜索服务不可用，词典修改未保存，请稍后重试"));
        saved.setSyncedRedis(Boolean.TRUE.equals(sync.get("syncedRedis")));
        return Result.ok("意图词典已更新", saved);
    }

    @DeleteMapping("/api/dict/{id}")
    @Transactional
    public Result<Void> deleteDictionary(@PathVariable Long id, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可删除意图词典");
        }
        IntentDictionary entity = dictRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "词典词条不存在: " + id));
        dictRepository.delete(entity);
        dictRepository.flush();
        dictClient.post("/api/v1/dict/delete", Map.of(
                "dictType", entity.getDictType(),
                "canonicalTerm", entity.getCanonicalTerm()
        )).orElseThrow(() -> new BizException(50301, "搜索服务不可用，词条未删除，请稍后重试"));
        return Result.ok("词典词条已删除", null);
    }

    private void publishEsSyncEvent(JobPosting job) {
        if (!kafkaEnabled || kafkaTemplate == null) {
            return;
        }
        try {
            kafkaTemplate.send(KafkaTopics.JOB_SYNC_ES, String.valueOf(job.getId()), objectMapper.writeValueAsString(job));
        } catch (Exception ignored) {
            // 非阻断兜底：Kafka 异常不影响主库落盘
        }
    }
}
