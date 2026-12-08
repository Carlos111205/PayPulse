package com.paypulse.backend.security;

import java.util.UUID;

/**
 * Authenticated principal for a device-signed request. Produced by
 * {@link DeviceSignatureFilter} after the request's ECDSA signature has been
 * verified against the device's enrolled hardware-backed public key.
 */
public record DevicePrincipal(UUID deviceId, String imei) {

    public static final String AUTHORITY = "ROLE_DEVICE";
}
