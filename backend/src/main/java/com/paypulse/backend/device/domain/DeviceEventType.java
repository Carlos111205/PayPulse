package com.paypulse.backend.device.domain;

/**
 * Security / lifecycle events reported by devices.
 */
public enum DeviceEventType {
    CLOCK_TAMPER,
    SIM_CHANGED,
    DEBUG_ENABLED,
    ADMIN_REMOVED_ATTEMPT,
    OFFLINE_SELF_LOCK,
    LOW_BATTERY
}
