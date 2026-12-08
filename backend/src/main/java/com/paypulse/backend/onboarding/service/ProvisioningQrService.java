package com.paypulse.backend.onboarding.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.common.config.PayPulseProperties;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.repo.ContractRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the Android Enterprise <b>Device Owner QR</b> provisioning payload.
 *
 * <p>The payload uses the real {@code android.app.extra.PROVISIONING_*} keys a
 * factory-reset device expects. The single-use enrollment token, contract
 * reference and API base URL travel inside
 * {@code PROVISIONING_ADMIN_EXTRAS_BUNDLE} so the freshly-provisioned DPC can
 * redeem itself without any manual input.
 */
@Service
public class ProvisioningQrService {

    private final ContractRepository contractRepository;
    private final EnrollmentService enrollmentService;
    private final PayPulseProperties properties;
    private final ObjectMapper objectMapper;

    public ProvisioningQrService(ContractRepository contractRepository,
                                 EnrollmentService enrollmentService,
                                 PayPulseProperties properties,
                                 ObjectMapper objectMapper) {
        this.contractRepository = contractRepository;
        this.enrollmentService = enrollmentService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public record ProvisioningQr(UUID contractId, String contractReference, String qrPayload,
                                 Instant tokenExpiresAt) {
    }

    @Transactional
    public ProvisioningQr generate(UUID contractId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown contract"));
        EnrollmentService.IssuedEnrollmentToken token = enrollmentService.issue(contractId);

        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("enrollment_token", token.token());
        extras.put("contract_reference", contract.getContractReference());
        extras.put("api_base_url", properties.baseUrl());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME",
                properties.devices().adminComponent());
        payload.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION",
                properties.devices().apkUrl());
        payload.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM",
                properties.devices().apkSignatureChecksum());
        payload.put("android.app.extra.PROVISIONING_SKIP_ENCRYPTION", false);
        payload.put("android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED", true);
        payload.put("android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE", extras);

        return new ProvisioningQr(contract.getId(), contract.getContractReference(), toJson(payload),
                token.expiresAt());
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to serialise provisioning payload");
        }
    }
}
