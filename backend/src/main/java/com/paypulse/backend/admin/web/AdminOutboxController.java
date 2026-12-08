package com.paypulse.backend.admin.web;

import com.paypulse.backend.command.domain.OutboxEvent;
import com.paypulse.backend.command.domain.OutboxStatus;
import com.paypulse.backend.command.repo.OutboxEventRepository;
import com.paypulse.backend.command.service.OutboxPublisher;
import com.paypulse.backend.security.AppUserPrincipal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Operator view and reprocessing controls for the transactional outbox,
 * including dead-lettered events (ADMIN only).
 */
@RestController
@RequestMapping("/api/v1/admin/outbox")
public class AdminOutboxController {

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxPublisher outboxPublisher;

    public AdminOutboxController(OutboxEventRepository outboxEventRepository,
                                 OutboxPublisher outboxPublisher) {
        this.outboxEventRepository = outboxEventRepository;
        this.outboxPublisher = outboxPublisher;
    }

    public record OutboxRow(UUID id, String aggregateType, UUID aggregateId, String eventType,
                            String status, int attempts, Instant nextAttemptAt,
                            Instant publishedAt, Instant createdAt) {
        static OutboxRow of(OutboxEvent e) {
            return new OutboxRow(e.getId(), e.getAggregateType(), e.getAggregateId(),
                    e.getEventType(), e.getStatus().name(),
                    e.getAttempts() == null ? 0 : e.getAttempts(),
                    e.getNextAttemptAt(), e.getPublishedAt(), e.getCreatedAt());
        }
    }

    @GetMapping
    public Page<OutboxRow> list(@RequestParam(required = false) OutboxStatus status,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "25") int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200));
        Page<OutboxEvent> result = status != null
                ? outboxEventRepository.findByStatusOrderByCreatedAtDesc(status, pageable)
                : outboxEventRepository.findAllByOrderByCreatedAtDesc(pageable);
        return result.map(OutboxRow::of);
    }

    @GetMapping("/counts")
    public Map<String, Long> counts() {
        return Map.of(
                "pending", outboxEventRepository.countByStatus(OutboxStatus.PENDING),
                "published", outboxEventRepository.countByStatus(OutboxStatus.PUBLISHED),
                "failed", outboxEventRepository.countByStatus(OutboxStatus.FAILED),
                "deadLetter", outboxEventRepository.countByStatus(OutboxStatus.DEAD_LETTER));
    }

    @PostMapping("/{eventId}/retry")
    public OutboxRow retryOne(@AuthenticationPrincipal AppUserPrincipal principal,
                              @PathVariable UUID eventId) {
        return OutboxRow.of(outboxPublisher.requeueDeadLetter(eventId, principal.id()));
    }

    @PostMapping("/retry-dead-letters")
    public Map<String, Integer> retryAllDeadLetters(@AuthenticationPrincipal AppUserPrincipal principal) {
        int requeued = outboxPublisher.requeueAllDeadLetters(principal.id());
        return Map.of("requeued", requeued);
    }
}
