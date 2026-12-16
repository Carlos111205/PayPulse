package com.paypulse.backend.device.service;

import com.paypulse.backend.command.domain.OutboxEvent;
import com.paypulse.backend.command.domain.OutboxStatus;
import com.paypulse.backend.command.repo.OutboxEventRepository;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.device.domain.CommandStatus;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.DeviceCommand;
import com.paypulse.backend.device.repo.DeviceCommandRepository;
import com.paypulse.backend.notification.service.NotificationService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Expires stale device commands and retries unacknowledged {@code SENT}
 * commands with exponential backoff, falling back to SMS when retries are
 * exhausted for critical enforcement commands.
 */
@Component
public class DeviceCommandRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(DeviceCommandRetryScheduler.class);
    public static final int MAX_ATTEMPTS = 5;
    private static final EnumSet<ContractStatus> LIVE_STATUSES = EnumSet.of(
            ContractStatus.ACTIVE, ContractStatus.WARNING, ContractStatus.LOCKED);

    @FunctionalInterface
    interface SmsFallbackSender {
        void send(UUID subjectId, String subjectType, String phoneNumber, String templateCode, String message);
    }

    private final DeviceCommandRepository commandRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ContractRepository contractRepository;
    private final SmsFallbackSender smsSender;
    private final Clock clock;

    @Autowired
    public DeviceCommandRetryScheduler(DeviceCommandRepository commandRepository,
                                       OutboxEventRepository outboxEventRepository,
                                       ContractRepository contractRepository,
                                       NotificationService notificationService,
                                       Clock clock) {
        this(commandRepository, outboxEventRepository, contractRepository, notificationService::sendSms, clock);
    }

    DeviceCommandRetryScheduler(DeviceCommandRepository commandRepository,
                                OutboxEventRepository outboxEventRepository,
                                ContractRepository contractRepository,
                                SmsFallbackSender smsSender,
                                Clock clock) {
        this.commandRepository = commandRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.contractRepository = contractRepository;
        this.smsSender = smsSender;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT60S", initialDelayString = "PT25S")
    @SchedulerLock(name = "device-command-retry", lockAtMostFor = "PT2M", lockAtLeastFor = "PT10S")
    @Transactional
    public void runScheduled() {
        processRetriesAndExpirations();
    }

    @Transactional
    public int processRetriesAndExpirations() {
        Instant now = clock.instant();
        int touched = 0;

        for (CommandStatus activeStatus : List.of(CommandStatus.PENDING, CommandStatus.SENT)) {
            List<DeviceCommand> expired = commandRepository.findByStatusAndExpiresAtBefore(activeStatus, now);
            for (DeviceCommand command : expired) {
                command.setStatus(CommandStatus.EXPIRED);
                commandRepository.save(command);
                touched++;
            }
        }

        List<DeviceCommand> unacked = commandRepository.findByStatusAndNextAttemptAtBefore(CommandStatus.SENT, now);
        for (DeviceCommand command : unacked) {
            if (command.getExpiresAt() != null && !command.getExpiresAt().isAfter(now)) {
                command.setStatus(CommandStatus.EXPIRED);
                commandRepository.save(command);
                touched++;
                continue;
            }
            int attempts = command.getAttempts() == null ? 1 : command.getAttempts();
            if (attempts >= MAX_ATTEMPTS) {
                command.setStatus(CommandStatus.FAILED);
                commandRepository.save(command);
                sendSmsFallback(command);
                log.warn("Device command {} ({}) marked FAILED after {} unacked attempts",
                        command.getCommandId(), command.getType(), attempts);
                touched++;
            } else {
                command.setStatus(CommandStatus.PENDING);
                commandRepository.save(command);
                enqueueHint(command.getDevice(), command.getCommandId(), command.getType(), now);
                touched++;
            }
        }
        return touched;
    }

    private void enqueueHint(Device device, String commandId, String type, Instant now) {
        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateType("DEVICE");
        event.setAggregateId(device.getId());
        event.setEventType("DEVICE_COMMAND_QUEUED");
        event.setPayload("{\"commandId\":\"" + commandId + "\",\"type\":\"" + type
                + "\",\"deviceId\":\"" + device.getId() + "\",\"retry\":true}");
        event.setStatus(OutboxStatus.PENDING);
        event.setAttempts(0);
        event.setNextAttemptAt(now);
        outboxEventRepository.save(event);
    }

    private void sendSmsFallback(DeviceCommand command) {
        if (!DeviceCommandService.TYPE_LOCK.equals(command.getType())
                && !DeviceCommandService.TYPE_UNLOCK.equals(command.getType())) {
            return;
        }
        Optional<Contract> contract = contractRepository.findFirstByDeviceIdAndStatusIn(
                command.getDevice().getId(), LIVE_STATUSES);
        contract.ifPresent(c -> smsSender.send(
                c.getCustomer().getId(),
                "CUSTOMER",
                c.getCustomer().getPhoneNumber(),
                "COMMAND_SMS_FALLBACK_" + command.getType(),
                "PayPulse notice for " + c.getContractReference() + ": please open the PayPulse app to sync."));
    }
}
