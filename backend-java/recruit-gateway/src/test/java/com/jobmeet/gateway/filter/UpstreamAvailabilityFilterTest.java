package com.jobmeet.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;

import static org.junit.jupiter.api.Assertions.*;

class UpstreamAvailabilityFilterTest {
    private final UpstreamAvailabilityFilter filter = new UpstreamAvailabilityFilter();

    @Test
    void connectionRefusedReturnsRetryableJson() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/ai/health"));
        filter.filter(exchange, ignored -> Mono.error(new ConnectException("internal details"))).block();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exchange.getResponse().getStatusCode());
        String body = exchange.getResponse().getBodyAsString().block();
        assertNotNull(body);
        assertTrue(body.contains("\"code\":50301"));
        assertFalse(body.contains("internal details"));
    }

    @Test
    void otherErrorsAreNotSwallowed() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/ai/health"));
        var original = new IllegalStateException("unexpected");
        assertSame(original, assertThrows(IllegalStateException.class,
                () -> filter.filter(exchange, ignored -> Mono.error(original)).block()));
    }
}
