package com.paypulse.backend.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

/**
 * Provides the application {@link Clock}. Production uses {@code systemUTC()};
 * tests can pin the clock via {@code paypulse.clock.fixed-epoch}.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock(@Value("${paypulse.clock.fixed-epoch:}") String fixedEpoch) {
        if (fixedEpoch != null && !fixedEpoch.isBlank()) {
            long epochSeconds = Long.parseLong(fixedEpoch.trim());
            return Clock.fixed(Instant.ofEpochSecond(epochSeconds), ZoneOffset.UTC);
        }
        return Clock.systemUTC();
    }
}
