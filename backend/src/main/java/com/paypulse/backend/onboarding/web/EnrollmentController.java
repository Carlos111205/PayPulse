package com.paypulse.backend.onboarding.web;

import com.paypulse.backend.device.service.PolicyLeaseService;
import com.paypulse.backend.onboarding.service.EnrollmentService;
import com.paypulse.backend.onboarding.service.ProvisioningQrService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Enrollment API.
 *
 * <ul>
 *   <li>{@code POST /api/v1/enrollment/tokens} — staff (any authenticated role)
 *       mints a single-use token for a contract. The raw token is returned once
 *       and never retrievable again.</li>
 *   <li>{@code POST /api/v1/enrollment/redeem} — the DPC redeems the token,
 *       submitting its hardware public key. Public endpoint, gated by the token.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/enrollment")
public class EnrollmentController {

    private final EnrollmentService enrollmentService;
    private final ProvisioningQrService provisioningQrService;

    public EnrollmentController(EnrollmentService enrollmentService,
                                ProvisioningQrService provisioningQrService) {
        this.enrollmentService = enrollmentService;
        this.provisioningQrService = provisioningQrService;
    }

    public record IssueTokenRequest(@NotNull UUID contractId) {
    }

    public record ProvisioningQrResponse(UUID contractId, String contractReference, String qrPayload,
                                         Instant tokenExpiresAt) {
    }

    public record IssuedTokenResponse(String token, UUID contractId, String contractReference, Instant expiresAt) {
    }

    public record RedeemRequest(
            @NotBlank String token,
            @NotBlank String devicePublicKey,
            String attestationSummary,
            String fcmToken,
            String osVersion,
            String dpcVersion) {
    }

    public record RedeemResponse(
            UUID deviceId,
            String contractReference,
            String imei,
            String leaseKid,
            String lease,
            String leaseSignature,
            Instant leaseExpiresAt) {
    }

    @PostMapping("/tokens")
    @ResponseStatus(HttpStatus.CREATED)
    public IssuedTokenResponse issue(@Valid @RequestBody IssueTokenRequest request) {
        EnrollmentService.IssuedEnrollmentToken issued = enrollmentService.issue(request.contractId());
        return new IssuedTokenResponse(issued.token(), issued.contractId(), issued.contractReference(),
                issued.expiresAt());
    }

    @GetMapping("/provisioning-qr/{contractId}")
    public ProvisioningQrResponse provisioningQr(@PathVariable UUID contractId) {
        ProvisioningQrService.ProvisioningQr qr = provisioningQrService.generate(contractId);
        return new ProvisioningQrResponse(qr.contractId(), qr.contractReference(), qr.qrPayload(),
                qr.tokenExpiresAt());
    }

    @PostMapping("/redeem")
    public RedeemResponse redeem(@Valid @RequestBody RedeemRequest request) {
        EnrollmentService.EnrolledDevice enrolled = enrollmentService.redeem(new EnrollmentService.RedeemCommand(
                request.token(), request.devicePublicKey(), request.attestationSummary(),
                request.fcmToken(), request.osVersion(), request.dpcVersion()));
        PolicyLeaseService.SignedLease lease = enrolled.lease();
        return new RedeemResponse(enrolled.deviceId(), enrolled.contractReference(), enrolled.imei(),
                lease.kid(), lease.payloadJson(), lease.signature(), lease.expiresAt());
    }
}
