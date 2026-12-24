package com.jobmeet.user.controller;

import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.JwtTokenUtil;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.user.entity.SysUser;
import com.jobmeet.user.repository.SysUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class AuthController {

    private final SysUserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final JwtTokenUtil jwtTokenUtil;
    private final String internalToken;

    public AuthController(
            SysUserRepository userRepository,
            @Value("${jobmeet.jwt.secret}") String secret,
            @Value("${jobmeet.jwt.expire-seconds:86400}") long expireSeconds,
            @Value("${INTERNAL_CALLBACK_TOKEN}") String internalToken
    ) {
        this.userRepository = userRepository;
        this.jwtTokenUtil = new JwtTokenUtil(secret, expireSeconds);
        this.internalToken = internalToken;
    }

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}

    public record RegisterRequest(
            @NotBlank String username,
            @NotBlank String password,
            @NotBlank String realName,
            @NotBlank String role,
            String email,
            String phone,
            Long companyId
    ) {}

    @PostMapping("/api/auth/register")
    public Result<Map<String, Object>> register(@Valid @RequestBody RegisterRequest req) {
        String normalizedUsername = req.username().trim();
        if (req.password().length() < 6) {
            throw new BizException(40001, "密码长度不能少于 6 位");
        }
        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new BizException(40902, "用户名已存在: " + normalizedUsername);
        }
        String normalizedRole = req.role().trim().toUpperCase();
        if ("ADMIN".equals(normalizedRole)) {
            throw new BizException(40300, "禁止自助注册管理员账号");
        }
        if (!List.of("CANDIDATE", "RECRUITER").contains(normalizedRole)) {
            throw new BizException("不支持的角色类型: " + req.role());
        }
        if (req.companyId() != null) {
            throw new BizException(40300, "禁止自助注册时直接绑定已有企业，请登录后提交企业入驻申请");
        }
        SysUser user = new SysUser();
        user.setUsername(normalizedUsername);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setRealName(req.realName().trim());
        user.setRole(normalizedRole);
        user.setEmail(req.email());
        user.setPhone(req.phone());
        user.setCompanyId(null);
        user.setStatus(1);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        SysUser saved = userRepository.save(user);

        String token = jwtTokenUtil.generateToken(saved.getId(), saved.getUsername(), saved.getRole(), saved.getCompanyId());
        return Result.ok("注册成功", buildAuthPayload(saved, token));
    }

    @PostMapping("/api/auth/login")
    public Result<Map<String, Object>> login(@Valid @RequestBody LoginRequest req) {
        SysUser user = userRepository.findByUsername(req.username().trim())
                .orElseThrow(() -> new BizException(40100, "账号或密码错误"));
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(40300, "账号已被禁用");
        }
        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new BizException(40100, "账号或密码错误");
        }
        String token = jwtTokenUtil.generateToken(user.getId(), user.getUsername(), user.getRole(), user.getCompanyId());
        return Result.ok("登录成功", buildAuthPayload(user, token));
    }

    @GetMapping("/api/users/me")
    public Result<Map<String, Object>> me(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.userId() == null) {
            throw new BizException(40100, "未认证用户");
        }
        SysUser user = userRepository.findById(ctx.userId())
                .orElseThrow(() -> new BizException(40400, "用户不存在"));
        return Result.ok(sanitizeUser(user));
    }

    /**
     * 刷新 JWT：当企业入驻审核通过绑定 companyId 后，客户端可换取包含最新 companyId 的 Token。
     */
    @PostMapping("/api/auth/refresh")
    public Result<Map<String, Object>> refreshToken(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.userId() == null) {
            throw new BizException(40100, "未认证用户");
        }
        SysUser user = userRepository.findById(ctx.userId())
                .orElseThrow(() -> new BizException(40400, "用户不存在"));
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(40300, "账号已被禁用");
        }
        String token = jwtTokenUtil.generateToken(user.getId(), user.getUsername(), user.getRole(), user.getCompanyId());
        return Result.ok("Token 已刷新", buildAuthPayload(user, token));
    }

    /**
     * 内部服务绑定企业接口：企业入驻审核通过后由 company-service 调用，为企业主绑定 companyId。
     */
    @PostMapping("/internal/users/{userId}/bind-company")
    public Result<Map<String, Object>> bindCompanyInternal(
            @PathVariable Long userId,
            @RequestHeader(value = UserContext.HEADER_INTERNAL_TOKEN, required = false) String token,
            @RequestBody Map<String, Object> body
    ) {
        if (!internalToken.equals(token)) {
            throw new BizException(40300, "非法内部回调凭证");
        }
        Object cidObj = body != null ? body.get("companyId") : null;
        Long companyId = cidObj instanceof Number n ? n.longValue() : null;
        if (companyId == null || companyId <= 0) {
            throw new BizException(40001, "缺少有效 companyId");
        }
        SysUser user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException(40400, "用户不存在: " + userId));
        if ("RECRUITER".equalsIgnoreCase(user.getRole()) && user.getCompanyId() == null) {
            user.setCompanyId(companyId);
            user.setUpdatedAt(LocalDateTime.now());
            userRepository.save(user);
        }
        return Result.ok("企业绑定已更新", sanitizeUser(user));
    }

    @GetMapping("/api/users")
    public Result<List<Map<String, Object>>> listUsers(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (!ctx.isAdmin()) {
            throw new BizException(40300, "仅平台管理员可查看用户列表");
        }
        return Result.ok(userRepository.findAll().stream().map(this::sanitizeUser).toList());
    }

    private Map<String, Object> buildAuthPayload(SysUser user, String token) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("token", token);
        data.put("user", sanitizeUser(user));
        return data;
    }

    private Map<String, Object> sanitizeUser(SysUser u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("realName", u.getRealName());
        m.put("email", u.getEmail());
        m.put("phone", u.getPhone());
        m.put("role", u.getRole());
        m.put("companyId", u.getCompanyId());
        m.put("status", u.getStatus());
        return m;
    }
}
