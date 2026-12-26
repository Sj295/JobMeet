package com.jobmeet.gateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;

/** 下游重启时返回可重试的业务错误，避免把连接失败当成网关内部异常。 */
@Component
@Order(-101)
public class UpstreamAvailabilityFilter implements GlobalFilter {
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return chain.filter(exchange).onErrorResume(ConnectException.class, ex -> {
            if (exchange.getResponse().isCommitted()) return Mono.error(ex);
            return JwtAuthGlobalFilter.errorResponse(exchange, HttpStatus.SERVICE_UNAVAILABLE,
                    50301, "服务暂不可用，请稍后重试");
        });
    }
}
