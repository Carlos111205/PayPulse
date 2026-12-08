package com.paypulse.backend.contract.domain;

/**
 * Payment status of a single installment schedule row.
 */
public enum InstallmentStatus {
    PENDING,
    PARTIAL,
    PAID,
    OVERDUE
}
