package com.paypulse.backend.device.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.command.domain.OutboxEvent;
import com.paypulse.backend.command.domain.OutboxStatus;
import com.paypulse.backend.command.repo.OutboxEventRepository;
import com.paypulse.backend.common.crypto.ServerSigningService;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.device.domain.CommandStatus;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.DeviceCommand;
import com.paypulse.backend.device.repo.DeviceCommandRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Queues signed commands for a device.
 *
 * <p>Command types: {@code LOCK}, {@code UNLOCK}, {@code WIPE},
 * {@code POLICY_REFRESH}. A command is persisted in {@code device_commands}
 * with status {@link CommandStatus#PENDING}; a matching outbox event triggers an
 * FCM wake-up (a hint only — the device also polls). When the device next
 * fetches its pending set, each command is returned inside a signed envelope the
 * DPC verifies before acting.
 */
@Service
public class DeviceCommandService {

    public static final String TYPE_LOCK = "LOCK";
    public static final String TYPE_UNLOCK = "UNLOCK";
    public static final String TYPE_WIPE = "WIPE";
    public static final String TYPE_POLICY_REFRESH = "POLICY_REFRESH";
    public static final String TYPE_PERMANENT_RELEASE = "PERMANENT_RELEASE";

    private final DeviceCommandRepository commandRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ServerSigningService signingService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public DeviceCommandService(DeviceCommandRepository commandRepository,
                                OutboxEventRepository outboxEventRepository,
                                ServerSigningService signingService,
                                ObjectMapper objectMapper,
                                Clock clock) {
        this.commandRepository = commandRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.signingService = signingService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** A command inside a signed envelope, ready to send to the DPC. */
    public record SignedCommand(String kid, String commandId, String type, String payload,
                                String issuedAt, String expiresAt, String signature) {
    }

    @Transactional
    public DeviceCommand enqueue(Device device, String type, String payloadJson, Duration ttl) {
        Instant now = clock.instant();
        DeviceCommand command = new DeviceCommand();
        command.setId(UUID.randomUUID());
        command.setCommandId(UUID.randomUUID().toString());
        command.setDevice(device);
        command.setType(type);
        command.setPayload(payloadJson);
        command.setStatus(CommandStatus.PENDING);
        command.setAttempts(0);
        command.setIssuedAt(now);
        command.setExpiresAt(now.plus(ttl));
        command.setNextAttemptAt(now);
        DeviceCommand saved = commandRepository.save(command);

        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateType("DEVICE");
        event.setAggregateId(device.getId());
        event.setEventType("DEVICE_COMMAND_QUEUED");
        event.setPayload(toJson(Map.of(
                "commandId", saved.getCommandId(),
                "type", type,
                "deviceId", device.getId().toString())));
        event.setStatus(OutboxStatus.PENDING);
        event.setAttempts(0);
        event.setNextAttemptAt(now);
        outboxEventRepository.save(event);

        return saved;
    }

    @Transactional
    public DeviceCommand enqueueLock(Device device, String reason) {
        return enqueue(device, TYPE_LOCK, toJson(Map.of("reason", reason == null ? "OVERDUE" : reason)),
                Duration.ofDays(7));
    }

    @Transactional
    public DeviceCommand enqueueUnlock(Device device) {
        return enqueue(device, TYPE_UNLOCK, toJson(Map.of()), Duration.ofDays(7));
    }

    @Transactional
    public DeviceCommand enqueueWipe(Device device, String reason) {
        return enqueue(device, TYPE_WIPE, toJson(Map.of("reason", reason == null ? "RECOVERY" : reason)),
                Duration.ofDays(14));
    }

    @Transactional
    public DeviceCommand enqueuePolicyRefresh(Device device) {
        return enqueue(device, TYPE_POLICY_REFRESH, toJson(Map.of()), Duration.ofDays(14));
    }

    @Transactional
    public DeviceCommand enqueueRelease(Device device) {
        return enqueue(device, TYPE_PERMANENT_RELEASE, toJson(Map.of()), Duration.ofDays(30));
    }

    /** Pending, unexpired commands for a device, oldest first. */
    @Transactional(readOnly = true)
    public List<DeviceCommand> pendingFor(Device device) {
        Instant now = clock.instant();
        return commandRepository.findByDeviceIdAndStatusOrderByIssuedAtAsc(device.getId(), CommandStatus.PENDING)
                .stream()
                .filter(c -> c.getExpiresAt() == null || c.getExpiresAt().isAfter(now))
                .toList();
    }

    /**
     * Wrap a stored command in a signed envelope and mark it {@code SENT}.
     * The signature covers a newline-delimited canonical string binding the
     * command identity, type, validity window and payload.
     */
    @Transactional
    public SignedCommand markSentAndSign(DeviceCommand command) {
        Instant now = clock.instant();
        String issuedAt = command.getIssuedAt() == null ? now.toString() : command.getIssuedAt().toString();
        String expiresAt = command.getExpiresAt() == null ? null : command.getExpiresAt().toString();
        String canonical = String.join("\n",
                command.getCommandId(),
                command.getType(),
                orEmpty(issuedAt),
                orEmpty(expiresAt),
                orEmpty(command.getPayload()));
        String signature = signingService.sign(canonical);

        int nextAttempt = (command.getAttempts() == null ? 0 : command.getAttempts()) + 1;
        command.setStatus(CommandStatus.SENT);
        command.setAttempts(nextAttempt);
        long backoffSeconds = 120L * (1L << Math.min(nextAttempt - 1, 5));
        command.setNextAttemptAt(now.plusSeconds(backoffSeconds));
        commandRepository.save(command);

        return new SignedCommand(signingService.currentKid(), command.getCommandId(), command.getType(),
                command.getPayload(), issuedAt, expiresAt, signature);
    }

    @Transactional
    public void acknowledge(String commandId) {
        DeviceCommand command = commandRepository.findByCommandId(commandId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown command: " + commandId));
        command.setStatus(CommandStatus.ACKED);
        command.setAckedAt(clock.instant());
        commandRepository.save(command);
    }

    @Transactional
    public void fail(String commandId) {
        DeviceCommand command = commandRepository.findByCommandId(commandId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown command: " + commandId));
        command.setStatus(CommandStatus.FAILED);
        commandRepository.save(command);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to serialise command payload");
        }
    }

    /** Small helper to build an ordered payload map. */
    public static Map<String, Object> payload(String key, Object value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, value);
        return map;
    }
}
