package com.paypulse.backend.device.domain;

/**
 * Delivery status recorded on the device command audit log.
 */
public enum CommandDeliveryStatus {
    PENDING,
    SENT,
    ACKED,
    FAILED,
    EXPIRED
}
