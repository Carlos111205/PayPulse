package com.paypulse.backend.command.domain;

/**
 * Publication status of a transactional outbox event.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED,
    DEAD_LETTER
}
