package com.paypulse.backend.identity.service;

import com.paypulse.backend.identity.domain.User;
import com.paypulse.backend.identity.repo.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ensures seeded dev users ({@code V90__seed_dev_data.sql}) have a usable
 * BCrypt password hash in local {@code dev} environments without mutating the
 * migration checksum.
 */
@Component
@Profile("dev")
public class DevSeedPasswordInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevSeedPasswordInitializer.class);
    static final String DEV_PASSWORD = "PayPulseDev123!";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public DevSeedPasswordInitializer(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        int updated = 0;
        for (User user : userRepository.findAll()) {
            if (user.getPasswordHash() != null && user.getPasswordHash().contains("DEVPLACEHOLDER")) {
                user.setPasswordHash(passwordEncoder.encode(DEV_PASSWORD));
                userRepository.save(user);
                updated++;
            }
        }
        if (updated > 0) {
            log.info("Initialized dev login password for {} seeded user(s)", updated);
        }
    }
}
