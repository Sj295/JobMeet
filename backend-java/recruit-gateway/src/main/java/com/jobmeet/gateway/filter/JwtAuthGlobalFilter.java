package com.jobmeet.gateway.filter;

import com.jobmeet.common.security.JwtTokenUtil;
import com.jobmeet.common.security.UserContext;
import io.jsonwebtoken.Claims;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * 统一网关 JWT 鉴权、TraceId 注入与用户信息透传过滤器。
 */
@Component
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {

    private static final List<String> PUBLIC_PREFIXES = List.of(
            "/api/auth/",
            "/api/jobs/public",
            "/api/jobs/search",
            "/api/companies/public",
            "/api/jobfairs/public",
            "/api/jobfairs/registration-counts",
            "/api/ai/health",
            "/api/ai/metrics",
            "/actuator/health",
            "/actuator/info"
    );

    private static final List<String> UNTRUSTED_IDENTITY_HEADERS = List.of(
            UserContext.HEADER_USER_ID,
            UserContext.HEADER_USERNAME,
            UserContext.HEADER_ROLE,
            UserContext.HEADER_COMPANY_ID,
            UserContext.HEADER_INTERNAL_TOKEN
    );

    private final JwtTokenUtil jwtTokenUtil;

    public JwtAuthGlobalFilter(
            @Value("${jobmeet.jwt.secret}") String secret,
            @Value("${jobmeet.jwt.expire-seconds:86400}") long expireSeconds
    ) {
        this.jwtTokenUtil = new JwtTokenUtil(secret, expireSeconds);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (request.getMethod() == HttpMethod.OPTIONS) {
            return chain.filter(exchange);
        }

        String path = request.getURI().getPath();
        if (path.startsWith("/internal/")) {
            return errorResponse(exchange, HttpStatus.FORBIDDEN, 40300, "禁止从外部访问内部回调接口");
        }

        String traceId = UUID.randomUUID().toString().substring(0, 8);
        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);

        // 公共接口若携带有效 Token 也透传身份，无 Token 直接放行（始终剥离客户端伪造的身份头与内部凭证头）
        boolean isPublic = PUBLIC_PREFIXES.stream().anyMatch(path::startsWith);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            if (isPublic) {
                ServerHttpRequest sanitized = sanitizeHeaders(request, traceId).build();
                return chain.filter(exchange.mutate().request(sanitized).build());
            }
            return errorResponse(exchange, HttpStatus.UNAUTHORIZED, 40100, "未登录或缺少 Bearer Token");
        }

        try {
            String token = authHeader.substring(7).trim();
            Claims claims = jwtTokenUtil.parseToken(token);
            Object uid = claims.get("uid");
            Object roleObj = claims.get("role");
            Object cid = claims.get("cid");
            String role = roleObj == null ? "" : String.valueOf(roleObj);

            if (requiresAdmin(path, request.getMethod()) && !"ADMIN".equalsIgnoreCase(role)) {
                return errorResponse(exchange, HttpStatus.FORBIDDEN, 40300, "需要管理员权限");
            }
            if (requiresRecruiterOrAdmin(path) && !"RECRUITER".equalsIgnoreCase(role) && !"ADMIN".equalsIgnoreCase(role)) {
                return errorResponse(exchange, HttpStatus.FORBIDDEN, 40300, "仅招聘方或管理员可访问该接口");
            }

            ServerHttpRequest.Builder builder = sanitizeHeaders(request, traceId)
                    .header(UserContext.HEADER_USER_ID, uid == null ? "" : String.valueOf(uid))
                    .header(UserContext.HEADER_USERNAME, claims.getSubject() == null ? "" : claims.getSubject())
                    .header(UserContext.HEADER_ROLE, role);
            if (cid != null) {
                builder.header(UserContext.HEADER_COMPANY_ID, String.valueOf(cid));
            }
            return chain.filter(exchange.mutate().request(builder.build()).build());
        } catch (Exception ex) {
            if (isPublic) {
                ServerHttpRequest sanitized = sanitizeHeaders(request, traceId).build();
                return chain.filter(exchange.mutate().request(sanitized).build());
            }
            return errorResponse(exchange, HttpStatus.UNAUTHORIZED, 40100, "Token 无效或已过期");
        }
    }

    private ServerHttpRequest.Builder sanitizeHeaders(ServerHttpRequest request, String traceId) {
        return request.mutate()
                .headers(headers -> UNTRUSTED_IDENTITY_HEADERS.forEach(headers::remove))
                .header("X-Trace-Id", traceId);
    }

    private boolean requiresAdmin(String path, HttpMethod method) {
        if (path.startsWith("/api/admin/") || path.startsWith("/api/bff/admin/")) {
            return true;
        }
        return method != HttpMethod.GET && (path.startsWith("/api/dict") || path.startsWith("/api/ai/dict"));
    }

    private boolean requiresRecruiterOrAdmin(String path) {
        return path.startsWith("/api/ai/jd/") || path.startsWith("/api/ai/analytics/");
    }

    private Mono<Void> errorResponse(ServerWebExchange exchange, HttpStatus status, int code, String message) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"code\":" + code + ",\"message\":\"" + message + "\",\"data\":null}";
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
