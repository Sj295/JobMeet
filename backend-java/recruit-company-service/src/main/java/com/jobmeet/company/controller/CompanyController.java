package com.jobmeet.company.controller;

import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.company.entity.Company;
import com.jobmeet.company.repository.CompanyRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
public class CompanyController {

    private static final Logger log = LoggerFactory.getLogger(CompanyController.class);

    private final CompanyRepository companyRepository;
    private final RestClient userServiceClient;
    private final String internalToken;

    public CompanyController(
            CompanyRepository companyRepository,
            @Value("${jobmeet.services.user:http://127.0.0.1:8101}") String userServiceUrl,
            @Value("${INTERNAL_CALLBACK_TOKEN}") String internalToken
    ) {
        this.companyRepository = companyRepository;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(4));
        this.userServiceClient = RestClient.builder().baseUrl(userServiceUrl).requestFactory(factory).build();
        this.internalToken = internalToken;
    }

    public record CreateCompanyRequest(
            @NotBlank String name,
            String shortName,
            @NotBlank String industry,
            @NotBlank String scale,
            @NotBlank String city,
            String address,
            String website,
            @NotBlank String licenseNo,
            String description
    ) {}

    public record UpdateCompanyRequest(
            String shortName,
            @NotBlank String industry,
            @NotBlank String scale,
            @NotBlank String city,
            String address,
            String website,
            String description
    ) {}

    public record AuditCompanyRequest(
            @NotBlank String auditStatus,
            String auditRemark,
            String riskLevel
    ) {}

    @GetMapping("/api/companies/public")
    public Result<List<Company>> listPublic() {
        return Result.ok(companyRepository.findByAuditStatus("APPROVED"));
    }

    @GetMapping("/api/companies/mine")
    public Result<List<Company>> listMine(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.userId() == null) {
            return Result.ok(List.of());
        }
        return Result.ok(companyRepository.findByOwnerUserId(ctx.userId()));
    }

    @GetMapping("/api/companies")
    public Result<List<Company>> list(@RequestParam(required = false) String auditStatus, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            return Result.ok(companyRepository.findByAuditStatus("APPROVED"));
        }
        if (ctx.isRecruiter()) {
            List<Company> approved = companyRepository.findByAuditStatus("APPROVED");
            List<Company> mine = ctx.userId() != null ? companyRepository.findByOwnerUserId(ctx.userId()) : List.of();
            java.util.LinkedHashMap<Long, Company> merged = new java.util.LinkedHashMap<>();
            approved.forEach(c -> merged.put(c.getId(), c));
            mine.forEach(c -> merged.put(c.getId(), c));
            return Result.ok(List.copyOf(merged.values()));
        }
        List<Company> list = (auditStatus != null && !auditStatus.isBlank())
                ? companyRepository.findByAuditStatus(auditStatus.trim().toUpperCase())
                : companyRepository.findAll();
        return Result.ok(list);
    }

    @GetMapping("/api/companies/{id}")
    public Result<Company> detail(@PathVariable Long id, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        Company c = companyRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "企业不存在: " + id));
        boolean isOwner = ctx.userId() != null && ctx.userId().equals(c.getOwnerUserId());
        boolean isSameCompany = ctx.companyId() != null && ctx.companyId().equals(c.getId());
        if (!"APPROVED".equalsIgnoreCase(c.getAuditStatus()) && !ctx.isAdmin() && !isOwner && !isSameCompany) {
            throw new BizException(40300, "无权查看未公开审核的企业详情");
        }
        return Result.ok(c);
    }

    @PostMapping("/api/companies")
    public Result<Company> onboard(@Valid @RequestBody CreateCompanyRequest req, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权提交企业入驻申请");
        }
        String fullName = req.name().trim();
        String rawShort = (req.shortName() != null && !req.shortName().isBlank()) ? req.shortName().trim() : fullName;
        String safeShort = rawShort.length() > 64 ? rawShort.substring(0, 64) : rawShort;

        Company c = new Company();
        c.setName(fullName.length() > 128 ? fullName.substring(0, 128) : fullName);
        c.setShortName(safeShort);
        c.setIndustry(req.industry().trim());
        c.setScale(req.scale().trim());
        c.setCity(req.city().trim());
        c.setAddress(req.address());
        c.setWebsite(req.website());
        c.setLicenseNo(req.licenseNo().trim());
        c.setDescription(req.description());
        c.setOwnerUserId(ctx.userId() != null ? ctx.userId() : 1L);
        c.setAuditStatus("PENDING");
        c.setRiskLevel("LOW");
        c.setCreatedAt(LocalDateTime.now());
        c.setUpdatedAt(LocalDateTime.now());
        return Result.ok("企业入驻申请已提交，等待风控审核", companyRepository.save(c));
    }

    @PutMapping("/api/companies/{id}")
    public Result<Company> updateCompany(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCompanyRequest req,
            HttpServletRequest request
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权修改企业资料");
        }
        Company c = companyRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "企业不存在: " + id));
        boolean isOwner = ctx.userId() != null && ctx.userId().equals(c.getOwnerUserId());
        boolean isSameCompany = ctx.companyId() != null && ctx.companyId().equals(c.getId());
        if (!ctx.isAdmin() && !isOwner && !isSameCompany) {
            throw new BizException(40300, "无权修改其他企业的档案资料");
        }
        if (req.shortName() != null && !req.shortName().isBlank()) {
            c.setShortName(req.shortName().trim());
        }
        c.setIndustry(req.industry().trim());
        c.setScale(req.scale().trim());
        c.setCity(req.city().trim());
        c.setAddress(req.address());
        c.setWebsite(req.website());
        c.setDescription(req.description());
        c.setUpdatedAt(LocalDateTime.now());
        return Result.ok("企业资料已更新", companyRepository.save(c));
    }

    @PostMapping("/api/admin/companies/{id}/audit")
    @Transactional
    public Result<Company> audit(
            @PathVariable Long id,
            @Valid @RequestBody AuditCompanyRequest req,
            HttpServletRequest request
    ) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可审核企业资质");
        }
        Company c = companyRepository.findById(id)
                .orElseThrow(() -> new BizException(40400, "企业不存在: " + id));
        String status = req.auditStatus().trim().toUpperCase();
        if (!List.of("APPROVED", "REJECTED", "PENDING").contains(status)) {
            throw new BizException("无效审核状态: " + status);
        }
        c.setAuditStatus(status);
        c.setAuditRemark(req.auditRemark());
        if (req.riskLevel() != null && !req.riskLevel().isBlank()) {
            String risk = req.riskLevel().trim().toUpperCase();
            if (!List.of("LOW", "MEDIUM", "HIGH").contains(risk)) {
                throw new BizException("无效风险等级: " + risk);
            }
            c.setRiskLevel(risk);
        }
        c.setUpdatedAt(LocalDateTime.now());
        Company saved = companyRepository.save(c);
        if ("APPROVED".equals(status) && saved.getOwnerUserId() != null) {
            try {
                userServiceClient.post()
                        .uri("/internal/users/" + saved.getOwnerUserId() + "/bind-company")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(UserContext.HEADER_INTERNAL_TOKEN, internalToken)
                        .body(Map.of("companyId", saved.getId()))
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception ex) {
                log.warn("Company binding failed, companyId={}, ownerUserId={}, cause={}",
                        saved.getId(), saved.getOwnerUserId(), ex.getClass().getSimpleName());
                throw new BizException(50301, "企业账号绑定失败，审核状态未更新，请稍后重试");
            }
        }
        return Result.ok("企业审核已更新", saved);
    }
}
