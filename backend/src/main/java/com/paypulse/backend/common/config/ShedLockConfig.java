package com.paypulse.backend.common.config;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.redis.spring.RedisLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * Distributed scheduler locking via ShedLock on Redis.
 *
 * <p>Scheduled jobs (outbox publishing, payment reconciliation, overdue
 * escalation) must run exactly once across however many backend instances are
 * deployed. ShedLock guarantees that by taking a time-bounded lock in Redis
 * around each job; a second instance skips the run rather than double-processing.
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class ShedLockConfig {

    @Bean
    public LockProvider lockProvider(RedisConnectionFactory connectionFactory) {
        return new RedisLockProvider(connectionFactory, "paypulse");
    }
}
