package com.paypulse.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * PayPulse backend entry point — a modular monolith for PAYG device financing
 * and MDM device locking.
 *
 * <p>Modules ({@code com.paypulse.backend.*}): identity, onboarding, contract,
 * ledger, payment, device, command, notification, audit, reporting, common.
 * Module boundaries are enforced by ArchUnit tests.
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class PayPulseApplication {

    public static void main(String[] args) {
        SpringApplication.run(PayPulseApplication.class, args);
    }
}
