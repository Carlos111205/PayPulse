package com.paypulse.backend.payment.domain;

/**
 * Status of an inbound payment transaction.
 */
public enum PaymentStatus {
    PENDING,
    SUCCESS,
    FAILED,
    REVERSED
}
