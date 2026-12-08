package com.paypulse.backend.contract.service;

import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.domain.GraceExtension;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.contract.repo.GraceExtensionRepository;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.repo.DeviceRepository;
import com.paypulse.backend.device.service.DeviceCommandService;
import com.paypulse.backend.lock.LockStateMachine;
import com.paypulse.backend.notification.service.NotificationService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;

/**
 * Drives overdue contracts through the escalation ladder
 * {@code ACTIVE → WARNING → LOCKED}.
 *
 * <p>Escalation is grace-aware: nothing happens until the contract's grace
 * period has elapsed, and a still-valid {@link GraceExtension} suspends
 * escalation entirely. Locking is always preceded by a warning notification, and
 * every transition goes through {@link LockStateMachine} so the lifecycle stays
 * in one place. Payment restores the service (see {@code PaymentService}).
 */
@Component
public class ContractLifecycleScheduler {

    private static final Logger log = LoggerFactory.getLogger(ContractLifecycleScheduler.class);

    /** How long after a WARNING a still-overdue contract is locked. */
    private static final long WARNING_WINDOW_HOURS = 48;

    private final ContractRepository contractRepository;
    private final GraceExtensionRepository graceExtensionRepository;
    private final DeviceRepository deviceRepository;
    private final LockStateMachine lockStateMachine;
    private final DeviceCommandService deviceCommandService;
    private final NotificationService notificationService;
    private final Clock clock;

    public ContractLifecycleScheduler(ContractRepository contractRepository,
                                      GraceExtensionRepository graceExtensionRepository,
                                      DeviceRepository deviceRepository,
                                      LockStateMachine lockStateMachine,
                                      DeviceCommandService deviceCommandService,
                                      NotificationService notificationService,
                                      Clock clock) {
        this.contractRepository = contractRepository;
        this.graceExtensionRepository = graceExtensionRepository;
        this.deviceRepository = deviceRepository;
        this.lockStateMachine = lockStateMachine;
        this.deviceCommandService = deviceCommandService;
        this.notificationService = notificationService;
        this.clock = clock;
    }

    @Scheduled(cron = "0 */5 * * * *", zone = "UTC")
    @SchedulerLock(name = "contract-escalation", lockAtMostFor = "PT5M", lockAtLeastFor = "PT30S")
    @Transactional
    public void escalateOverdue() {
        Instant now = clock.instant();
        List<Contract> due = contractRepository.findDueBeforeByStatuses(
                EnumSet.of(ContractStatus.ACTIVE, ContractStatus.WARNING), now, PageRequest.of(0, 200));
        for (Contract contract : due) {
            try {
                escalate(contract, now);
            } catch (Exception e) {
                log.error("Failed to escalate contract {}", contract.getContractReference(), e);
            }
        }
        if (!due.isEmpty()) {
            log.debug("Escalation pass evaluated {} overdue contract(s)", due.size());
        }
    }

    private void escalate(Contract contract, Instant now) {
        if (contract.getNextDueDate() == null) {
            return;
        }
        if (hasActiveExtension(contract, now)) {
            return;
        }
        long graceHours = contract.getGracePeriodHours() == null ? 0 : contract.getGracePeriodHours();
        Instant graceEnds = contract.getNextDueDate().plus(Duration.ofHours(graceHours));
        if (now.isBefore(graceEnds)) {
            return;
        }
        long hoursOverdue = Duration.between(contract.getNextDueDate(), now).toHours();

        if (contract.getStatus() == ContractStatus.ACTIVE) {
            transition(contract, ContractStatus.WARNING, now);
            notificationService.sendSms(contract.getCustomer().getId(), "CUSTOMER",
                    contract.getCustomer().getPhoneNumber(), "PAYMENT_OVERDUE_WARNING",
                    "Your PayPulse installment for " + contract.getContractReference()
                            + " is overdue. Please pay to avoid your device being locked.");
        } else if (contract.getStatus() == ContractStatus.WARNING
                && hoursOverdue >= graceHours + WARNING_WINDOW_HOURS) {
            transition(contract, ContractStatus.LOCKED, now);
            notificationService.sendSms(contract.getCustomer().getId(), "CUSTOMER",
                    contract.getCustomer().getPhoneNumber(), "DEVICE_LOCKED",
                    "Your PayPulse device " + contract.getContractReference()
                            + " has been locked for non-payment. Pay now to restore it. Support: "
                            + "see your app.");
        }
    }

    private boolean hasActiveExtension(Contract contract, Instant now) {
        List<GraceExtension> extensions =
                graceExtensionRepository.findByContractIdOrderByExpiresAtDesc(contract.getId());
        return !extensions.isEmpty() && extensions.get(0).getExpiresAt().isAfter(now);
    }

    private void transition(Contract contract, ContractStatus target, Instant now) {
        lockStateMachine.requireTransition(contract.getStatus(), target);
        contract.setStatus(target);
        Device device = contract.getDevice();
        device.setLockStatus(lockStateMachine.deviceStatusFor(target));
        if (target == ContractStatus.LOCKED) {
            device.setLockReason("OVERDUE");
        }
        deviceRepository.save(device);
        contractRepository.save(contract);

        if (target == ContractStatus.LOCKED) {
            deviceCommandService.enqueueLock(device, "OVERDUE");
        } else {
            deviceCommandService.enqueuePolicyRefresh(device);
        }
        log.info("Contract {} escalated to {}", contract.getContractReference(), target);
    }
}
