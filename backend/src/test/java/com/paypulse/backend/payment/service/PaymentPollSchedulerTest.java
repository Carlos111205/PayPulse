package com.paypulse.backend.payment.service;

import com.paypulse.backend.payment.domain.PaymentStatus;
import com.paypulse.backend.payment.domain.PaymentTransaction;
import com.paypulse.backend.payment.repo.PaymentTransactionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentPollSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    @Mock PaymentTransactionRepository paymentRepository;

    private final List<UUID> polledIds = new ArrayList<>();
    private final Set<UUID> confirmedIds = new HashSet<>();
    private PaymentPollScheduler scheduler;

    @BeforeEach
    void setUp() {
        polledIds.clear();
        confirmedIds.clear();
        scheduler = new PaymentPollScheduler(
                paymentRepository,
                id -> {
                    polledIds.add(id);
                    return confirmedIds.contains(id);
                },
                new SimpleMeterRegistry(),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void pollsEligiblePendingPaymentsAndSkipsVeryFreshOnes() {
        PaymentTransaction fresh = tx(NOW.minusSeconds(2), "http://mock/poll/1");
        PaymentTransaction eligible = tx(NOW.minusSeconds(30), "http://mock/poll/2");
        when(paymentRepository.findTop100ByStatusOrderByCreatedAtAsc(PaymentStatus.PENDING))
                .thenReturn(List.of(fresh, eligible));
        confirmedIds.add(eligible.getId());

        int confirmed = scheduler.pollPendingPayments();

        assertThat(confirmed).isEqualTo(1);
        assertThat(polledIds).containsExactly(eligible.getId());
    }

    @Test
    void expiresOldPendingPaymentsThatRemainUnconfirmed() {
        PaymentTransaction stale = tx(NOW.minusSeconds(25 * 3600L), "http://mock/poll/3");
        when(paymentRepository.findTop100ByStatusOrderByCreatedAtAsc(PaymentStatus.PENDING))
                .thenReturn(List.of(stale));
        when(paymentRepository.findById(stale.getId())).thenReturn(Optional.of(stale));

        int confirmed = scheduler.pollPendingPayments();

        assertThat(confirmed).isZero();
        assertThat(polledIds).containsExactly(stale.getId());
        assertThat(stale.getStatus()).isEqualTo(PaymentStatus.FAILED);
        verify(paymentRepository).save(any(PaymentTransaction.class));
    }

    private static PaymentTransaction tx(Instant createdAt, String pollUrl) {
        PaymentTransaction tx = new PaymentTransaction();
        tx.setId(UUID.randomUUID());
        tx.setStatus(PaymentStatus.PENDING);
        tx.setPollUrl(pollUrl);
        ReflectionTestUtils.setField(tx, "createdAt", createdAt);
        return tx;
    }
}
