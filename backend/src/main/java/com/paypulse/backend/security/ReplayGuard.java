package com.paypulse.backend.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Replay protection for signed device requests. A nonce may be seen once within
 * its validity window; a repeat is treated as a replay and rejected.
 *
 * <p>Backed by Redis when reachable so the guard is shared across instances. If
 * Redis is unavailable the guard degrades to a bounded in-memory set and logs a
 * warning — it must never silently allow replays when it can help it, but it
 * must also never block the whole API on a cache outage.
 */
@Component
public class ReplayGuard {

    private static final Logger log = LoggerFactory.getLogger(ReplayGuard.class);
    private static final String KEY_PREFIX = "pp:nonce:";

    private final StringRedisTemplate redis;
    private final Map<String, Long> inMemory = new ConcurrentHashMap<>();
    private static final int MAX_IN_MEMORY = 100_000;

    public ReplayGuard(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * @return {@code true} if this nonce has not been seen before (accept);
     *         {@code false} if it is a replay (reject).
     */
    public boolean firstUse(String scope, String nonce, Duration ttl) {
        String key = KEY_PREFIX + scope + ':' + nonce;
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(key, "1", ttl);
            return Boolean.TRUE.equals(ok);
        } catch (Exception e) {
            log.warn("Replay guard falling back to in-memory (Redis unavailable): {}", e.getMessage());
            return inMemoryFirstUse(key, ttl);
        }
    }

    private synchronized boolean inMemoryFirstUse(String key, Duration ttl) {
        long now = System.currentTimeMillis();
        inMemory.values().removeIf(expiry -> expiry < now);
        if (inMemory.size() >= MAX_IN_MEMORY) {
            Iterator<String> it = inMemory.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        Long previous = inMemory.putIfAbsent(key, now + ttl.toMillis());
        return previous == null;
    }
}
