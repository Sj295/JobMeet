package com.jobmeet.common.idempotency;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 轻量幂等守卫：支持在本地单机与分布式场景下防重（微服务可结合 Redis SETNX + MySQL 唯一索引双保险）。
 */
public class IdempotencyGuard {

    private record LockEntry(String token, long expiresAt) {}

    private final ConcurrentHashMap<String, LockEntry> localLocks = new ConcurrentHashMap<>();

    public String tryAcquireToken(String key, Duration ttl) {
        long now = System.currentTimeMillis();
        long expiresAt = now + ttl.toMillis();
        localLocks.entrySet().removeIf(entry -> entry.getValue().expiresAt() < now);
        String token = UUID.randomUUID().toString();
        LockEntry next = new LockEntry(token, expiresAt);
        LockEntry previous = localLocks.putIfAbsent(key, next);
        if (previous == null) {
            return token;
        }
        if (previous.expiresAt() < now && localLocks.replace(key, previous, next)) {
            return token;
        }
        return null;
    }

    public boolean tryAcquire(String key, Duration ttl) {
        return tryAcquireToken(key, ttl) != null;
    }

    public void release(String key, String token) {
        if (token == null) {
            return;
        }
        localLocks.computeIfPresent(key, (k, existing) -> token.equals(existing.token()) ? null : existing);
    }

    public void release(String key) {
        localLocks.remove(key);
    }
}
