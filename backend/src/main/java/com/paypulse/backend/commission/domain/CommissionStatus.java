package com.paypulse.backend.commission.domain;

/**
 * Settlement status of an agent commission accrual.
 */
public enum CommissionStatus {
    PENDING,
    APPROVED,
    PAID,
    CANCELLED
}
