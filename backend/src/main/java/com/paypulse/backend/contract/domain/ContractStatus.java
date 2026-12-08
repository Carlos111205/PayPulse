package com.paypulse.backend.contract.domain;

/**
 * Lifecycle status of a financing contract.
 */
public enum ContractStatus {
    PENDING_PROVISIONING,
    ACTIVE,
    WARNING,
    LOCKED,
    UNLOCKED_PERMANENT,
    CLOSED,
    DEFAULTED
}
