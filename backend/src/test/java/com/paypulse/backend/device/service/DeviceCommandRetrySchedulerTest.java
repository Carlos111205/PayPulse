package com.paypulse.backend.device.service;

import com.paypulse.backend.command.domain.OutboxEvent;
import com.paypulse.backend.command.repo.OutboxEventRepository;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.customer.domain.Customer;
import com.paypulse.backend.device.domain.CommandStatus;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.DeviceCommand;
import com.paypulse.backend.device.repo.DeviceCommandRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceCommandRetrySchedulerTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    @Mock DeviceCommandRepository commandRepository;
    @Mock OutboxEventRepository outboxEventRepository;
    @Mock ContractRepository contractRepository;
    @Mock DeviceCommandRetryScheduler.SmsFallbackSender smsSender;

    private DeviceCommandRetryScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new DeviceCommandRetryScheduler(
                commandRepository,
                outboxEventRepository,
                contractRepository,
                smsSender,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void expiresStaleCommandsAndRequeuesUnackedCommands() {
        Device device = new Device();
        device.setId(UUID.randomUUID());

        DeviceCommand expired = cmd(device, CommandStatus.PENDING, 0, NOW.minusSeconds(60));
        DeviceCommand retryable = cmd(device, CommandStatus.SENT, 1, NOW.plusSeconds(3600));

        when(commandRepository.findByStatusAndExpiresAtBefore(CommandStatus.PENDING, NOW))
                .thenReturn(List.of(expired));
        when(commandRepository.findByStatusAndExpiresAtBefore(CommandStatus.SENT, NOW))
                .thenReturn(List.of());
        when(commandRepository.findByStatusAndNextAttemptAtBefore(CommandStatus.SENT, NOW))
                .thenReturn(List.of(retryable));

        int touched = scheduler.processRetriesAndExpirations();

        assertThat(touched).isEqualTo(2);
        assertThat(expired.getStatus()).isEqualTo(CommandStatus.EXPIRED);
        assertThat(retryable.getStatus()).isEqualTo(CommandStatus.PENDING);
        verify(outboxEventRepository).save(any(OutboxEvent.class));
    }

    @Test
    void marksExhaustedLockCommandFailedAndSendsSmsFallback() {
        Device device = new Device();
        device.setId(UUID.randomUUID());

        Customer customer = new Customer();
        customer.setId(UUID.randomUUID());
        customer.setPhoneNumber("+263771234567");

        Contract contract = new Contract();
        contract.setId(UUID.randomUUID());
        contract.setContractReference("PP-ABC234");
        contract.setCustomer(customer);

        DeviceCommand exhausted = cmd(device, CommandStatus.SENT, DeviceCommandRetryScheduler.MAX_ATTEMPTS,
                NOW.plusSeconds(3600));
        exhausted.setType(DeviceCommandService.TYPE_LOCK);

        when(commandRepository.findByStatusAndExpiresAtBefore(any(), eq(NOW))).thenReturn(List.of());
        when(commandRepository.findByStatusAndNextAttemptAtBefore(CommandStatus.SENT, NOW))
                .thenReturn(List.of(exhausted));
        when(contractRepository.findFirstByDeviceIdAndStatusIn(eq(device.getId()), any()))
                .thenReturn(Optional.of(contract));

        scheduler.processRetriesAndExpirations();

        assertThat(exhausted.getStatus()).isEqualTo(CommandStatus.FAILED);
        verify(smsSender).send(
                eq(customer.getId()), eq("CUSTOMER"), eq("+263771234567"),
                eq("COMMAND_SMS_FALLBACK_LOCK"), any());
    }

    private static DeviceCommand cmd(Device device, CommandStatus status, int attempts, Instant expiresAt) {
        DeviceCommand cmd = new DeviceCommand();
        cmd.setId(UUID.randomUUID());
        cmd.setCommandId(UUID.randomUUID().toString());
        cmd.setDevice(device);
        cmd.setType(DeviceCommandService.TYPE_UNLOCK);
        cmd.setStatus(status);
        cmd.setAttempts(attempts);
        cmd.setExpiresAt(expiresAt);
        cmd.setNextAttemptAt(NOW.minusSeconds(10));
        return cmd;
    }
}
