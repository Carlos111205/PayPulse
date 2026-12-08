package com.paypulse.backend.device.domain;

/**
 * Current lock state of a financed device.
 */
public enum LockStatus {
    PENDING_PROVISIONING,
    ACTIVE,
    WARNING,
    LOCKED,
    UNLOCKED_PERMANENT
}
