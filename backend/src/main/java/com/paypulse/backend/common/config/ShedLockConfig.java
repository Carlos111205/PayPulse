package com.paypulse.backend.common.config;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Distributed scheduler locking via ShedLock on PostgreSQL.
 *
 * <p>Scheduled jobs (outbox publishing, payment reconciliation, overdue
 * escalation) must run exactly once across however many backend instances are
 * deployed. ShedLock guarantees that by taking a time-bounded lock in the
 * {@code shedlock} table (see {@code V6__shedlock.sql}) around each job; a second
 * instance skips the run rather than double-processing. Lock expiry is evaluated
 * against the database clock so it stays correct across skewed hosts.
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class ShedLockConfig {

    @Bean
    public LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder()
                        .withJdbcTemplate(new JdbcTemplate(dataSource))
                        .usingDbTime()
                        .build());
    }
}
