package com.paypulse.backend.admin.web;

import com.paypulse.backend.audit.domain.AuditLog;
import com.paypulse.backend.audit.repo.AuditLogRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Read-only audit-trail viewer for the admin console (ADMIN only).
 */
@RestController
@RequestMapping("/api/v1/admin/audit")
public class AdminAuditController {

    private final AuditLogRepository auditLogRepository;

    public AdminAuditController(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    public record AuditRow(UUID id, UUID actorId, String actorType, String action, String entityType,
                           UUID entityId, String reason, String beforeState, String afterState,
                           String requestId, Instant createdAt) {
        static AuditRow of(AuditLog log) {
            return new AuditRow(log.getId(), log.getActorId(), log.getActorType(), log.getAction(),
                    log.getEntityType(), log.getEntityId(), log.getReason(), log.getBeforeState(),
                    log.getAfterState(), log.getRequestId(), log.getCreatedAt());
        }
    }

    @GetMapping
    public Page<AuditRow> list(@RequestParam(required = false) String entityType,
                               @RequestParam(required = false) UUID entityId,
                               @RequestParam(required = false) UUID actorId,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "50") int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<AuditLog> result;
        if (entityType != null && entityId != null) {
            result = auditLogRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc(entityType, entityId, pageable);
        } else if (actorId != null) {
            result = auditLogRepository.findByActorIdOrderByCreatedAtDesc(actorId, pageable);
        } else {
            result = auditLogRepository.findAllByOrderByCreatedAtDesc(pageable);
        }
        return result.map(AuditRow::of);
    }
}
