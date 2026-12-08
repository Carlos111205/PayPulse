package com.paypulse.backend.command.service;

import com.paypulse.backend.audit.domain.AuditLog;
import com.paypulse.backend.audit.repo.AuditLogRepository;
import com.paypulse.backend.command.domain.OutboxEvent;
import com.paypulse.backend.command.domain.OutboxStatus;
import com.paypulse.backend.command.repo.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxPublisherTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    @Mock OutboxEventRepository outboxEventRepository;
    @Mock OutboxDispatcher dispatcher;
    @Mock AuditLogRepository auditLogRepository;

    private OutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new OutboxPublisher(
                outboxEventRepository,
                dispatcher,
                auditLogRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void publishPending_marksEventPublishedWhenDispatchSucceeds() {
        OutboxEvent event = event(OutboxStatus.PENDING, 0, NOW.minusSeconds(1));
        when(outboxEventRepository.findTop100ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .thenReturn(List.of(event));

        publisher.publishPending();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isEqualTo(NOW);
        verify(outboxEventRepository).save(event);
    }

    @Test
    void publishPending_schedulesExponentialBackoffOnTransientFailure() {
        OutboxEvent event = event(OutboxStatus.PENDING, 1, NOW.minusSeconds(1));
        when(outboxEventRepository.findTop100ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .thenReturn(List.of(event));
        doThrow(new RuntimeException("FCM unavailable")).when(dispatcher).dispatch(event);

        publisher.publishPending();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getAttempts()).isEqualTo(2);
        // 5s * 2^2 = 20s
        assertThat(event.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(20));
        verify(auditLogRepository, never()).save(any(AuditLog.class));
    }

    @Test
    void publishPending_deadLettersAndAuditsAfterMaxAttempts() {
        OutboxEvent event = event(OutboxStatus.PENDING, OutboxPublisher.MAX_ATTEMPTS - 1, NOW.minusSeconds(1));
        when(outboxEventRepository.findTop100ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .thenReturn(List.of(event));
        doThrow(new RuntimeException("Permanent transport error")).when(dispatcher).dispatch(event);

        publisher.publishPending();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.DEAD_LETTER);
        assertThat(event.getAttempts()).isEqualTo(OutboxPublisher.MAX_ATTEMPTS);
        verify(auditLogRepository).save(any(AuditLog.class));
    }

    @Test
    void publishPending_skipsEventsWhoseBackoffWindowHasNotElapsed() {
        OutboxEvent event = event(OutboxStatus.PENDING, 2, NOW.plusSeconds(60));
        when(outboxEventRepository.findTop100ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .thenReturn(List.of(event));

        publisher.publishPending();

        verify(dispatcher, never()).dispatch(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void requeueDeadLetter_resetsAttemptsAndReturnsToPending() {
        OutboxEvent event = event(OutboxStatus.DEAD_LETTER, OutboxPublisher.MAX_ATTEMPTS, null);
        when(outboxEventRepository.findById(event.getId())).thenReturn(Optional.of(event));
        when(outboxEventRepository.save(event)).thenReturn(event);

        OutboxEvent requeued = publisher.requeueDeadLetter(event.getId(), UUID.randomUUID());

        assertThat(requeued.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(requeued.getAttempts()).isZero();
        assertThat(requeued.getNextAttemptAt()).isEqualTo(NOW);
        verify(auditLogRepository).save(any(AuditLog.class));
    }

    private static OutboxEvent event(OutboxStatus status, int attempts, Instant nextAttemptAt) {
        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateType("DEVICE");
        event.setAggregateId(UUID.randomUUID());
        event.setEventType("DEVICE_COMMAND_QUEUED");
        event.setPayload("{\"type\":\"LOCK\"}");
        event.setStatus(status);
        event.setAttempts(attempts);
        event.setNextAttemptAt(nextAttemptAt);
        return event;
    }
}
