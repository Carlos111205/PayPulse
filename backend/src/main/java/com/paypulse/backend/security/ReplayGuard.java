package com.paypulse.backend.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Replay protection for signed device requests. A nonce may be seen once within
 * its validity window; a repeat is treated as a replay and rejected.
 *
 * <p>The guard is backed by a bounded in-memory expiry map. That keeps the
 * backend dependency-free (no external cache) for local / single-instance
 * deployments; a multi-instance deployment should back this with a shared store
 * (e.g. the database) so the guard spans instances.
 */
@Component
public class ReplayGuard {

    private static final Logger log = LoggerFactory.getLogger(ReplayGuard.class);
    private static final String KEY_PREFIX = "pp:nonce:";
    private static final int MAX_IN_MEMORY = 100_000;

    private final Map<String, Long> inMemory = new ConcurrentHashMap<>();

    /**
     * @return {@code true} if this nonce has not been seen before (accept);
     *         {@code false} if it is a replay (reject).
     */
    public boolean firstUse(String scope, String nonce, Duration ttl) {
        return firstUse(KEY_PREFIX + scope + ':' + nonce, ttl);
    }

    private synchronized boolean firstUse(String key, Duration ttl) {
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
        if (previous != null) {
            log.debug("Replay detected for nonce key {}", key);
        }
        return previous == null;
    }
}
