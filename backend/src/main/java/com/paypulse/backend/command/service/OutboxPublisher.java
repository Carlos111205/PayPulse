package com.paypulse.backend.command.service;

import com.paypulse.backend.audit.domain.AuditLog;
import com.paypulse.backend.audit.repo.AuditLogRepository;
import com.paypulse.backend.command.domain.OutboxEvent;
import com.paypulse.backend.command.domain.OutboxStatus;
import com.paypulse.backend.command.repo.OutboxEventRepository;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Transactional-outbox relay.
 *
 * <p>Domain code writes events to {@code outbox_events} in the same transaction
 * as the state change (so the event is never lost and never precedes the
 * change). This relay polls pending events and dispatches them — for device
 * commands that means an FCM wake-up hint; the device still polls on its own, so
 * a dropped hint is harmless. Failures are retried with exponential backoff and
 * eventually dead-lettered for operator inspection and reprocessing.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    public static final int MAX_ATTEMPTS = 8;
    private static final Duration BASE_BACKOFF = Duration.ofSeconds(5);

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxDispatcher dispatcher;
    private final AuditLogRepository auditLogRepository;
    private final Clock clock;

    public OutboxPublisher(OutboxEventRepository outboxEventRepository,
                           OutboxDispatcher dispatcher,
                           AuditLogRepository auditLogRepository,
                           Clock clock) {
        this.outboxEventRepository = outboxEventRepository;
        this.dispatcher = dispatcher;
        this.auditLogRepository = auditLogRepository;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT15S", initialDelayString = "PT10S")
    @SchedulerLock(name = "outbox-publisher", lockAtMostFor = "PT2M", lockAtLeastFor = "PT5S")
    @Transactional
    public void publishPending() {
        Instant now = clock.instant();
        List<OutboxEvent> pending = outboxEventRepository.findTop100ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
        for (OutboxEvent event : pending) {
            if (event.getNextAttemptAt() != null && event.getNextAttemptAt().isAfter(now)) {
                continue;
            }
            try {
                dispatcher.dispatch(event);
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(now);
            } catch (Exception e) {
                int attempts = (event.getAttempts() == null ? 0 : event.getAttempts()) + 1;
                event.setAttempts(attempts);
                if (attempts >= MAX_ATTEMPTS) {
                    event.setStatus(OutboxStatus.DEAD_LETTER);
                    recordAudit(null, "SYSTEM", "OUTBOX_DEAD_LETTER", event,
                            "Dead-lettered after " + attempts + " attempts: " + e.getMessage());
                    log.error("Outbox event {} dead-lettered after {} attempts", event.getId(), attempts, e);
                } else {
                    long backoffSeconds = BASE_BACKOFF.getSeconds() * (1L << Math.min(attempts, 6));
                    event.setNextAttemptAt(now.plusSeconds(backoffSeconds));
                    log.warn("Outbox event {} failed (attempt {}), retrying in {}s",
                            event.getId(), attempts, backoffSeconds);
                }
            }
            outboxEventRepository.save(event);
        }
    }

    /** Re-queue a single dead-lettered outbox event for immediate retry. */
    @Transactional
    public OutboxEvent requeueDeadLetter(UUID eventId, UUID actorId) {
        OutboxEvent event = outboxEventRepository.findById(eventId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown outbox event"));
        if (event.getStatus() != OutboxStatus.DEAD_LETTER && event.getStatus() != OutboxStatus.FAILED) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "Only DEAD_LETTER or FAILED outbox events can be requeued");
        }
        resetToPending(event, clock.instant());
        recordAudit(actorId, "USER", "OUTBOX_REQUEUED", event, "Operator requeued outbox event");
        return outboxEventRepository.save(event);
    }

    /** Re-queue all dead-lettered outbox events for immediate retry. */
    @Transactional
    public int requeueAllDeadLetters(UUID actorId) {
        Instant now = clock.instant();
        List<OutboxEvent> dead = outboxEventRepository.findByStatus(OutboxStatus.DEAD_LETTER);
        for (OutboxEvent event : dead) {
            resetToPending(event, now);
            outboxEventRepository.save(event);
        }
        if (!dead.isEmpty()) {
            AuditLog audit = new AuditLog();
            audit.setId(UUID.randomUUID());
            audit.setActorId(actorId);
            audit.setActorType("USER");
            audit.setAction("OUTBOX_BULK_REQUEUED");
            audit.setEntityType("OUTBOX");
            audit.setReason("Operator requeued " + dead.size() + " dead-letter outbox event(s)");
            auditLogRepository.save(audit);
        }
        return dead.size();
    }

    private void resetToPending(OutboxEvent event, Instant now) {
        event.setStatus(OutboxStatus.PENDING);
        event.setAttempts(0);
        event.setNextAttemptAt(now);
        event.setPublishedAt(null);
    }

    private void recordAudit(UUID actorId, String actorType, String action, OutboxEvent event, String reason) {
        AuditLog audit = new AuditLog();
        audit.setId(UUID.randomUUID());
        audit.setActorId(actorId);
        audit.setActorType(actorType);
        audit.setAction(action);
        audit.setEntityType("OUTBOX");
        audit.setEntityId(event.getId());
        audit.setReason(reason);
        audit.setAfterState("{\"status\":\"" + event.getStatus().name() + "\",\"attempts\":" + event.getAttempts() + "}");
        auditLogRepository.save(audit);
    }
}
