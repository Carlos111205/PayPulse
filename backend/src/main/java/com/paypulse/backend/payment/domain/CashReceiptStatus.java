package com.paypulse.backend.payment.domain;

/**
 * Reconciliation status of a cash receipt collected in the field.
 */
public enum CashReceiptStatus {
    PENDING,
    RECONCILED,
    REVERSED
}
