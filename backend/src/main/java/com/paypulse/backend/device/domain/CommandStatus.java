package com.paypulse.backend.device.domain;

/**
 * Lifecycle status of a queued device command.
 */
public enum CommandStatus {
    PENDING,
    SENT,
    ACKED,
    EXPIRED,
    FAILED
}
