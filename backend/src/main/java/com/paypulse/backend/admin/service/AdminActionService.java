package com.paypulse.backend.admin.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.common.config.PayPulseProperties;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.domain.GraceExtension;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.contract.repo.GraceExtensionRepository;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.repo.DeviceRepository;
import com.paypulse.backend.device.service.DeviceCommandService;
import com.paypulse.backend.identity.domain.Role;
import com.paypulse.backend.identity.domain.User;
import com.paypulse.backend.identity.repo.UserRepository;
import com.paypulse.backend.lock.LockStateMachine;
import com.paypulse.backend.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Privileged device/contract actions performed by an administrator.
 *
 * <p>Every method requires a non-blank {@code reason}, routes the status change
 * through {@link LockStateMachine}, queues the appropriate signed command, and
 * writes an {@link AuditService} entry. A permanent release additionally
 * enforces <b>four-eyes</b>: unless the outstanding balance is already zero, a
 * second, distinct administrator must approve the action.
 */
@Service
public class AdminActionService {

    private static final Logger log = LoggerFactory.getLogger(AdminActionService.class);

    private final ContractRepository contractRepository;
    private final DeviceRepository deviceRepository;
    private final GraceExtensionRepository graceExtensionRepository;
    private final UserRepository userRepository;
    private final LockStateMachine lockStateMachine;
    private final DeviceCommandService deviceCommandService;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final PayPulseProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AdminActionService(ContractRepository contractRepository,
                              DeviceRepository deviceRepository,
                              GraceExtensionRepository graceExtensionRepository,
                              UserRepository userRepository,
                              LockStateMachine lockStateMachine,
                              DeviceCommandService deviceCommandService,
                              AuditService auditService,
                              NotificationService notificationService,
                              PayPulseProperties properties,
                              ObjectMapper objectMapper,
                              Clock clock) {
        this.contractRepository = contractRepository;
        this.deviceRepository = deviceRepository;
        this.graceExtensionRepository = graceExtensionRepository;
        this.userRepository = userRepository;
        this.lockStateMachine = lockStateMachine;
        this.deviceCommandService = deviceCommandService;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** Force a device into the LOCKED state regardless of the schedule. */
    @Transactional
    public Contract forceLock(UUID contractId, UUID actorId, String reason) {
        requireReason(reason);
        Contract contract = lockContract(contractId);
        ContractStatus from = contract.getStatus();
        lockStateMachine.requireTransition(from, ContractStatus.LOCKED);
        contract.setStatus(ContractStatus.LOCKED);

        Device device = contract.getDevice();
        device.setLockStatus(lockStateMachine.deviceStatusFor(ContractStatus.LOCKED));
        device.setLockReason(reason);
        device.setTemporaryUnlockUntil(null);
        deviceRepository.save(device);
        contractRepository.save(contract);
        deviceCommandService.enqueueLock(device, reason);

        auditService.record(actorId, "USER", "MANUAL_LOCK", "CONTRACT", contract.getId(), reason,
                state("status", from.name()), state("status", ContractStatus.LOCKED.name()));
        notify(contract, "DEVICE_LOCKED",
                "Your PayPulse device " + contract.getContractReference()
                        + " has been locked. Please contact support.");
        log.info("Contract {} manually locked by {} ({})", contract.getContractReference(), actorId, reason);
        return contract;
    }

    /**
     * Temporarily unlock a device until {@code until}. The device is ACTIVE for
     * the window and is re-evaluated by the escalation scheduler afterwards.
     */
    @Transactional
    public Contract temporaryUnlock(UUID contractId, UUID actorId, String reason, Instant until) {
        requireReason(reason);
        if (until == null || !until.isAfter(clock.instant())) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Temporary unlock expiry must be in the future");
        }
        Contract contract = lockContract(contractId);
        ContractStatus from = contract.getStatus();
        lockStateMachine.requireTransition(from, ContractStatus.ACTIVE);
        contract.setStatus(ContractStatus.ACTIVE);

        Device device = contract.getDevice();
        device.setLockStatus(lockStateMachine.deviceStatusFor(ContractStatus.ACTIVE));
        device.setTemporaryUnlockUntil(until);
        device.setLockReason(reason);
        deviceRepository.save(device);
        contractRepository.save(contract);
        deviceCommandService.enqueueUnlock(device);

        auditService.record(actorId, "USER", "TEMPORARY_UNLOCK", "CONTRACT", contract.getId(), reason,
                state("status", from.name()), state("status", ContractStatus.ACTIVE.name()));
        log.info("Contract {} temporarily unlocked until {} by {} ({})",
                contract.getContractReference(), until, actorId, reason);
        return contract;
    }

    /** Grant a grace extension that suspends overdue escalation until it expires. */
    @Transactional
    public GraceExtension grantGrace(UUID contractId, UUID actorId, String reason, Duration duration) {
        requireReason(reason);
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Grace duration must be positive");
        }
        Contract contract = lockContract(contractId);
        int used = contract.getMaxExtensionsUsed() == null ? 0 : contract.getMaxExtensionsUsed();
        int max = properties.policy().maxGraceExtensions();
        if (used >= max) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "Contract has exhausted its " + max + " grace extensions");
        }
        User approver = userRepository.findById(actorId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown approver"));

        Instant expiresAt = clock.instant().plus(duration);
        GraceExtension extension = new GraceExtension();
        extension.setId(UUID.randomUUID());
        extension.setContract(contract);
        extension.setReason(reason);
        extension.setApprovedBy(approver);
        extension.setExpiresAt(expiresAt);
        graceExtensionRepository.save(extension);

        contract.setMaxExtensionsUsed(used + 1);
        contractRepository.save(contract);

        auditService.record(actorId, "USER", "GRANT_GRACE", "CONTRACT", contract.getId(), reason,
                state("extensionsUsed", String.valueOf(used)),
                state("extensionsUsed", String.valueOf(used + 1), "expiresAt", expiresAt.toString()));
        notify(contract, "GRACE_GRANTED",
                "A grace period has been applied to " + contract.getContractReference()
                        + " until " + expiresAt + ". No action is required right now.");
        log.info("Contract {} granted grace until {} by {} ({})",
                contract.getContractReference(), expiresAt, actorId, reason);
        return extension;
    }

    /**
     * Permanently release a device (clears Device Owner on the phone). Requires a
     * second, distinct ADMIN approver unless the contract is already settled.
     */
    @Transactional
    public Contract permanentRelease(UUID contractId, UUID actorId, String reason, String secondApproverEmail) {
        requireReason(reason);
        Contract contract = lockContract(contractId);
        Money owed = Money.of(contract.getPrincipalBalance(), contract.getCurrency());

        if (owed.isPositive()) {
            if (secondApproverEmail == null || secondApproverEmail.isBlank()) {
                throw new ApiException(ErrorCode.FORBIDDEN,
                        "Permanent release with an outstanding balance requires a second approver");
            }
            User second = userRepository.findByEmail(secondApproverEmail.trim().toLowerCase())
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Second approver not found"));
            if (second.getRole() != Role.ADMIN) {
                throw new ApiException(ErrorCode.FORBIDDEN, "Second approver must be an administrator");
            }
            if (second.getId().equals(actorId)) {
                throw new ApiException(ErrorCode.FORBIDDEN, "The second approver must be a different user");
            }
        }

        ContractStatus from = contract.getStatus();
        lockStateMachine.requireTransition(from, ContractStatus.UNLOCKED_PERMANENT);
        contract.setStatus(ContractStatus.UNLOCKED_PERMANENT);

        Device device = contract.getDevice();
        device.setLockStatus(lockStateMachine.deviceStatusFor(ContractStatus.UNLOCKED_PERMANENT));
        device.setLockReason(reason);
        device.setTemporaryUnlockUntil(null);
        deviceRepository.save(device);
        contractRepository.save(contract);
        deviceCommandService.enqueueRelease(device);

        auditService.record(actorId, "USER", "PERMANENT_RELEASE", "CONTRACT", contract.getId(), reason,
                state("status", from.name()),
                state("status", ContractStatus.UNLOCKED_PERMANENT.name(),
                        "balance", owed.amount().toPlainString(),
                        "secondApprover", secondApproverEmail == null ? "" : secondApproverEmail));
        notify(contract, "PERMANENT_RELEASE",
                "Congratulations! " + contract.getContractReference()
                        + " is now fully released. You own this phone.");
        log.info("Contract {} permanently released by {} ({})", contract.getContractReference(), actorId, reason);
        return contract;
    }

    private Contract lockContract(UUID contractId) {
        Contract contract = contractRepository.findByIdForUpdate(contractId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown contract"));
        if (lockStateMachine.isTerminal(contract.getStatus())) {
            throw new ApiException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "Contract " + contract.getContractReference() + " is in a terminal state "
                            + contract.getStatus());
        }
        return contract;
    }

    private void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "A reason is required for this action");
        }
    }

    private void notify(Contract contract, String template, String message) {
        notificationService.sendSms(contract.getCustomer().getId(), "CUSTOMER",
                contract.getCustomer().getPhoneNumber(), template, message);
    }

    private String state(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to serialise audit state");
        }
    }
}
