package com.paypulse.backend.onboarding.service;

import com.paypulse.backend.common.config.PayPulseProperties;
import com.paypulse.backend.common.crypto.Hashing;
import com.paypulse.backend.common.crypto.PemUtil;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.LockStatus;
import com.paypulse.backend.device.repo.DeviceRepository;
import com.paypulse.backend.device.service.DeviceCommandService;
import com.paypulse.backend.device.service.PolicyLeaseService;
import com.paypulse.backend.onboarding.domain.EnrollmentToken;
import com.paypulse.backend.onboarding.repo.EnrollmentTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Device enrollment: issues a single-use, short-TTL token for a contract, and
 * redeems it to bind a device's hardware-backed public key to that contract.
 *
 * <p>The raw token is shown to the field agent once (rendered as a QR code in
 * the admin app) and never stored — only its SHA-256 hash is persisted. On
 * redemption the device submits the ECDSA public key generated in its hardware
 * keystore; the key is stored so subsequent device calls can be authenticated by
 * signature (see {@code DeviceSignatureFilter}). The contract moves from
 * {@code PENDING_PROVISIONING} to {@code ACTIVE} only on successful redemption.
 */
@Service
public class EnrollmentService {

    private static final int TOKEN_BYTES = 32;

    private final EnrollmentTokenRepository enrollmentTokenRepository;
    private final ContractRepository contractRepository;
    private final DeviceRepository deviceRepository;
    private final DeviceCommandService deviceCommandService;
    private final PolicyLeaseService policyLeaseService;
    private final PayPulseProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public EnrollmentService(EnrollmentTokenRepository enrollmentTokenRepository,
                             ContractRepository contractRepository,
                             DeviceRepository deviceRepository,
                             DeviceCommandService deviceCommandService,
                             PolicyLeaseService policyLeaseService,
                             PayPulseProperties properties,
                             Clock clock) {
        this.enrollmentTokenRepository = enrollmentTokenRepository;
        this.contractRepository = contractRepository;
        this.deviceRepository = deviceRepository;
        this.deviceCommandService = deviceCommandService;
        this.policyLeaseService = policyLeaseService;
        this.properties = properties;
        this.clock = clock;
    }

    /** A freshly minted enrollment token; {@code token} is returned exactly once. */
    public record IssuedEnrollmentToken(String token, UUID contractId, String contractReference, Instant expiresAt) {
    }

    /** The device details supplied when redeeming a token. */
    public record RedeemCommand(
            String token,
            String devicePublicKey,
            String attestationSummary,
            String fcmToken,
            String osVersion,
            String dpcVersion) {
    }

    /** The outcome of a successful redemption. */
    public record EnrolledDevice(UUID deviceId, String contractReference, String imei,
                                 PolicyLeaseService.SignedLease lease) {
    }

    @Transactional
    public IssuedEnrollmentToken issue(UUID contractId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown contract"));
        if (contract.getStatus() == ContractStatus.CLOSED || contract.getStatus() == ContractStatus.DEFAULTED) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "Cannot enroll a device for a " + contract.getStatus() + " contract");
        }

        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        Instant now = clock.instant();
        EnrollmentToken token = new EnrollmentToken();
        token.setId(UUID.randomUUID());
        token.setTokenHash(Hashing.sha256Hex(raw));
        token.setContract(contract);
        token.setExpiresAt(now.plus(Duration.ofMinutes(properties.devices().enrollmentTtlMinutes())));
        enrollmentTokenRepository.save(token);

        return new IssuedEnrollmentToken(raw, contract.getId(), contract.getContractReference(), token.getExpiresAt());
    }

    @Transactional
    public EnrolledDevice redeem(RedeemCommand cmd) {
        if (cmd.token() == null || cmd.token().isBlank()) {
            throw new ApiException(ErrorCode.TOKEN_INVALID, "Enrollment token is required");
        }
        if (cmd.devicePublicKey() == null || cmd.devicePublicKey().isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "devicePublicKey is required");
        }
        try {
            PemUtil.readPublicKey(cmd.devicePublicKey(), "EC");
        } catch (Exception e) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "devicePublicKey is not a valid EC public key");
        }

        EnrollmentToken token = enrollmentTokenRepository.findByTokenHash(Hashing.sha256Hex(cmd.token()))
                .orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID, "Unknown enrollment token"));
        Instant now = clock.instant();
        if (token.getUsedAt() != null) {
            throw new ApiException(ErrorCode.TOKEN_INVALID, "Enrollment token has already been used");
        }
        if (token.getExpiresAt().isBefore(now)) {
            throw new ApiException(ErrorCode.TOKEN_EXPIRED, "Enrollment token has expired");
        }

        Contract contract = token.getContract();
        Device device = contract.getDevice();
        device.setDevicePublicKey(cmd.devicePublicKey());
        if (cmd.attestationSummary() != null) {
            device.setAttestationSummary(cmd.attestationSummary());
        }
        if (cmd.fcmToken() != null && !cmd.fcmToken().isBlank()) {
            device.setFcmToken(cmd.fcmToken());
        }
        if (cmd.osVersion() != null) {
            device.setOsVersion(cmd.osVersion());
        }
        if (cmd.dpcVersion() != null) {
            device.setDpcVersion(cmd.dpcVersion());
        }

        if (contract.getStatus() == ContractStatus.PENDING_PROVISIONING) {
            contract.setStatus(ContractStatus.ACTIVE);
        }
        device.setLockStatus(LockStatus.ACTIVE);
        device.setLastHeartbeatAt(now);

        token.setUsedAt(now);
        token.setDevice(device);

        deviceRepository.save(device);
        contractRepository.save(contract);
        enrollmentTokenRepository.save(token);

        deviceCommandService.enqueuePolicyRefresh(device);

        PolicyLeaseService.SignedLease lease = policyLeaseService.issue(device, contract,
                com.paypulse.backend.common.money.Money.of(contract.getPrincipalBalance(), contract.getCurrency()),
                now);

        return new EnrolledDevice(device.getId(), contract.getContractReference(), device.getImei1(), lease);
    }
}
