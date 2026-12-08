package com.paypulse.backend.admin.service;

import com.paypulse.backend.audit.domain.AuditLog;
import com.paypulse.backend.audit.repo.AuditLogRepository;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Writes APPEND-ONLY audit rows for privileged actions.
 *
 * <p>Every manual lock/unlock, grace extension, permanent release, role change
 * and user deactivation records an {@link AuditLog} carrying the actor, the
 * mandatory reason, and the before/after state. The request id from the SLF4J
 * MDC is captured so an audit row can be correlated with the log line and the
 * inbound HTTP request.
 */
@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void record(UUID actorId, String actorType, String action, String entityType, UUID entityId,
                       String reason, String beforeState, String afterState) {
        AuditLog log = new AuditLog();
        log.setId(UUID.randomUUID());
        log.setActorId(actorId);
        log.setActorType(actorType);
        log.setAction(action);
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setReason(reason);
        log.setBeforeState(beforeState);
        log.setAfterState(afterState);
        log.setRequestId(MDC.get("requestId"));
        auditLogRepository.save(log);
    }
}
