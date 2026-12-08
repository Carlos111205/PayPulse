package com.paypulse.backend.device.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.common.config.PayPulseProperties;
import com.paypulse.backend.common.crypto.ServerSigningService;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.device.domain.Device;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds and signs the offline policy lease handed to the DPC on every
 * heartbeat.
 *
 * <p>"The server is the only source of truth; the phone is a verifier." The
 * lease is the server's signed assertion of the device's current policy. The
 * DPC caches the last lease and, while offline, self-enforces exactly that
 * policy until the lease expires (see {@code maxOfflineDays}). It is signed with
 * the server's ECDSA key and carries a {@code kid} so it survives key rotation.
 *
 * <p>The payload also carries a trusted-time anchor ({@code serverEpochMillis})
 * so the device can compare its own wall clock against the server's and detect
 * tampering.
 */
@Service
public class PolicyLeaseService {

    private static final int LEASE_VERSION = 1;

    private final ServerSigningService signingService;
    private final PayPulseProperties properties;
    private final ObjectMapper objectMapper;

    public PolicyLeaseService(ServerSigningService signingService,
                              PayPulseProperties properties,
                              ObjectMapper objectMapper) {
        this.signingService = signingService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * The exact, signed content of a policy lease. Field order is significant
     * only in that the device verifies the signature over the received bytes;
     * it never re-serialises.
     */
    public record LeasePayload(
            int v,
            String deviceId,
            String contractReference,
            String imei,
            String lockStatus,
            String lockReason,
            String nextDueDate,
            Money amountDue,
            String graceUntil,
            String temporaryUnlockUntil,
            long serverEpochMillis,
            String leaseIssuedAt,
            String leaseExpiresAt,
            int heartbeatIntervalMinutes,
            int maxOfflineDays,
            boolean allowEmergencyCalls,
            String ussdEcocash,
            String ussdInnbucks,
            String supportPhone,
            String apkUrl,
            String apkSignatureChecksum,
            String adminComponent) {
    }

    /** A lease payload together with the {@code kid} and base64 signature. */
    public record SignedLease(String kid, LeasePayload payload, String payloadJson, String signature,
                              Instant expiresAt) {
    }

    /**
     * Issue a signed lease for a device. {@code contract} may be {@code null}
     * if the device has no active financing (e.g. already released) — the lease
     * then simply states the device's own lock status.
     */
    public SignedLease issue(Device device, Contract contract, Money amountDue, Instant now) {
        Instant issuedAt = now;
        Instant expiresAt = now.plus(Duration.ofDays(properties.policy().leaseValidDays()));

        String lockStatus = device.getLockStatus() == null ? null : device.getLockStatus().name();
        String nextDueDate = contract != null && contract.getNextDueDate() != null
                ? contract.getNextDueDate().toString() : null;
        String graceUntil = contract != null && contract.getNextDueDate() != null
                ? contract.getNextDueDate()
                        .plus(contract.getGracePeriodHours() == null ? 0 : contract.getGracePeriodHours(),
                                ChronoUnit.HOURS)
                        .toString()
                : null;

        LeasePayload payload = new LeasePayload(
                LEASE_VERSION,
                device.getId().toString(),
                contract == null ? null : contract.getContractReference(),
                device.getImei1(),
                lockStatus,
                device.getLockReason(),
                nextDueDate,
                amountDue,
                graceUntil,
                device.getTemporaryUnlockUntil() == null ? null : device.getTemporaryUnlockUntil().toString(),
                issuedAt.toEpochMilli(),
                issuedAt.toString(),
                expiresAt.toString(),
                properties.policy().heartbeatIntervalMinutes(),
                properties.policy().maxOfflineDays(),
                true,
                properties.policy().ussdEcocash(),
                properties.policy().ussdInnbucks(),
                properties.policy().supportPhone(),
                properties.devices().apkUrl(),
                properties.devices().apkSignatureChecksum(),
                properties.devices().adminComponent());

        String json = toJson(payload);
        String signature = signingService.sign(json);
        return new SignedLease(signingService.currentKid(), payload, json, signature, expiresAt);
    }

    private String toJson(LeasePayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to serialise policy lease");
        }
    }

    /** Convenience for building the {@code amountDue} map used in reports. */
    public Map<String, Object> describe(SignedLease lease) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kid", lease.kid());
        out.put("signature", lease.signature());
        out.put("expiresAt", lease.expiresAt().toString());
        out.put("payload", lease.payload());
        return out;
    }
}
