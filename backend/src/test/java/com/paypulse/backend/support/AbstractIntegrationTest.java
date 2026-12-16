package com.paypulse.backend.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Base class for PostgreSQL-backed integration tests.
 *
 * <p>Tests run against a real PostgreSQL database — no Docker / Testcontainers.
 * The connection is taken from {@code application-test.yml} and defaults to a
 * local {@code paypulse_test} database; override with the standard
 * {@code SPRING_DATASOURCE_*} environment variables when needed. Flyway
 * migrations under {@code classpath:db/migration} run automatically as the
 * context starts, so every test sees the real production schema — the same DDL
 * that guards {@code ddl-auto: validate}.
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {
}
