package com.paypulse.backend.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base class for Testcontainers-backed integration tests.
 *
 * <p>One PostgreSQL and one Redis container are started once for the whole test
 * suite (the "singleton container" pattern) and shared by every subclass, so we
 * pay the container start-up cost a single time. The dynamic ports are wired
 * into Spring via {@link DynamicPropertySource}.
 *
 * <p>The Flyway migrations under {@code classpath:db/migration} run automatically
 * as the context starts, so every test sees the real production schema — the
 * same DDL that guards {@code ddl-auto: validate}.
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("paypulse_core")
                    .withUsername("paypulse")
                    .withPassword("paypulse");

    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7-alpine")
                    .withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void registerContainers(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }
}
