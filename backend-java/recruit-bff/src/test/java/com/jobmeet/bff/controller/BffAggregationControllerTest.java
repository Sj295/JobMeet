package com.jobmeet.bff.controller;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static com.jobmeet.bff.controller.BffAggregationController.readWithRetry;
import static org.junit.jupiter.api.Assertions.*;

class BffAggregationControllerTest {
    @Test
    void recoversAfterColdStartTimeout() {
        var calls = new AtomicInteger();
        String value = readWithRetry(() -> {
            if (calls.incrementAndGet() == 1) throw new ResourceAccessException("slow", new SocketTimeoutException());
            return "ready";
        });
        assertEquals("ready", value);
        assertEquals(2, calls.get());
    }

    @Test
    void boundsReadTimeoutRetries() {
        var calls = new AtomicInteger();
        assertThrows(ResourceAccessException.class, () -> readWithRetry(() -> {
            calls.incrementAndGet();
            throw new ResourceAccessException("slow", new SocketTimeoutException());
        }));
        assertEquals(2, calls.get());
    }

    @Test
    void doesNotRetryConnectionRefusal() {
        var calls = new AtomicInteger();
        assertThrows(ResourceAccessException.class, () -> readWithRetry(() -> {
            calls.incrementAndGet();
            throw new ResourceAccessException("offline", new ConnectException());
        }));
        assertEquals(1, calls.get());
    }
}
