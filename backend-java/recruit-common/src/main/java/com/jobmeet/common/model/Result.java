package com.jobmeet.common.model;

import java.util.UUID;

public record Result<T>(
        int code,
        String message,
        T data,
        String traceId,
        long timestamp
) {
    public static <T> Result<T> ok(T data) {
        return new Result<>(200, "ok", data, UUID.randomUUID().toString().substring(0, 8), System.currentTimeMillis());
    }

    public static <T> Result<T> ok(String message, T data) {
        return new Result<>(200, message, data, UUID.randomUUID().toString().substring(0, 8), System.currentTimeMillis());
    }

    public static <T> Result<T> fail(int code, String message) {
        return new Result<>(code, message, null, UUID.randomUUID().toString().substring(0, 8), System.currentTimeMillis());
    }
}
