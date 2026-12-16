package com.paypulse.backend.payment.service;

import com.paypulse.backend.payment.domain.PaymentStatus;
import com.paypulse.backend.payment.domain.PaymentTransaction;
import com.paypulse.backend.payment.repo.PaymentTransactionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Periodically polls pending gateway payments whose webhook may have been
 * delayed or dropped, confirming them server-side via {@link PaymentService#pollAndConfirm}.
 */
@Component
public class PaymentPollScheduler {

    private static final Logger log = LoggerFactory.getLogger(PaymentPollScheduler.class);
    private static final Duration MIN_AGE_BEFORE_POLL = Duration.ofSeconds(10);
    private static final Duration MAX_PENDING_AGE = Duration.ofHours(24);

    private final PaymentTransactionRepository paymentRepository;
    private final Predicate<UUID> confirmPayment;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    @Autowired
    public PaymentPollScheduler(PaymentTransactionRepository paymentRepository,
                                PaymentService paymentService,
                                MeterRegistry meterRegistry,
                                Clock clock) {
        this(paymentRepository, paymentService::pollAndConfirm, meterRegistry, clock);
    }

    PaymentPollScheduler(PaymentTransactionRepository paymentRepository,
                         Predicate<UUID> confirmPayment,
                         MeterRegistry meterRegistry,
                         Clock clock) {
        this.paymentRepository = paymentRepository;
        this.confirmPayment = confirmPayment;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT60S", initialDelayString = "PT30S")
    @SchedulerLock(name = "payment-poll-scheduler", lockAtMostFor = "PT4M", lockAtLeastFor = "PT10S")
    public void runScheduled() {
        pollPendingPayments();
    }

    public int pollPendingPayments() {
        Instant now = clock.instant();
        Instant minCreated = now.minus(MIN_AGE_BEFORE_POLL);
        Instant expireBefore = now.minus(MAX_PENDING_AGE);

        List<PaymentTransaction> pending =
                paymentRepository.findTop100ByStatusOrderByCreatedAtAsc(PaymentStatus.PENDING);

        int confirmed = 0;
        for (PaymentTransaction tx : pending) {
            if (tx.getCreatedAt() != null && tx.getCreatedAt().isAfter(minCreated)) {
                continue;
            }
            if (tx.getPollUrl() == null || tx.getPollUrl().isBlank()) {
                if (tx.getCreatedAt() != null && tx.getCreatedAt().isBefore(expireBefore)) {
                    tx.setStatus(PaymentStatus.FAILED);
                    paymentRepository.save(tx);
                }
                continue;
            }
            meterRegistry.counter("paypulse.payments.polled").increment();
            try {
                if (confirmPayment.test(tx.getId())) {
                    confirmed++;
                    meterRegistry.counter("paypulse.payments.poll_confirmed").increment();
                } else if (tx.getCreatedAt() != null && tx.getCreatedAt().isBefore(expireBefore)) {
                    PaymentTransaction refreshed = paymentRepository.findById(tx.getId()).orElse(null);
                    if (refreshed != null && refreshed.getStatus() == PaymentStatus.PENDING) {
                        refreshed.setStatus(PaymentStatus.FAILED);
                        paymentRepository.save(refreshed);
                    }
                }
            } catch (Exception e) {
                log.warn("Failed polling pending payment {}: {}", tx.getGatewayReference(), e.getMessage());
            }
        }
        if (confirmed > 0) {
            log.info("Payment poll scheduler confirmed {} pending payment(s)", confirmed);
        }
        return confirmed;
    }
}
