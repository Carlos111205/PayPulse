package com.paypulse.backend.device.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.DeviceEvent;
import com.paypulse.backend.device.domain.DeviceEventType;
import com.paypulse.backend.device.repo.DeviceEventRepository;
import com.paypulse.backend.device.repo.DeviceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Handles a device heartbeat: records presence/telemetry, evaluates tamper
 * signals, then returns a freshly signed policy lease plus any pending signed
 * commands.
 *
 * <p>This is the server side of "the phone is a verifier": the DPC trusts
 * nothing on-device, and each heartbeat re-asserts the authoritative policy.
 */
@Service
public class DeviceHeartbeatService {

    private static final Logger log = LoggerFactory.getLogger(DeviceHeartbeatService.class);

    private static final EnumSet<ContractStatus> LIVE_CONTRACT_STATUSES =
            EnumSet.of(ContractStatus.PENDING_PROVISIONING, ContractStatus.ACTIVE,
                    ContractStatus.WARNING, ContractStatus.LOCKED);

    private final DeviceRepository deviceRepository;
    private final ContractRepository contractRepository;
    private final DeviceEventRepository deviceEventRepository;
    private final PolicyLeaseService policyLeaseService;
    private final DeviceCommandService deviceCommandService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public DeviceHeartbeatService(DeviceRepository deviceRepository,
                                  ContractRepository contractRepository,
                                  DeviceEventRepository deviceEventRepository,
                                  PolicyLeaseService policyLeaseService,
                                  DeviceCommandService deviceCommandService,
                                  ObjectMapper objectMapper,
                                  Clock clock) {
        this.deviceRepository = deviceRepository;
        this.contractRepository = contractRepository;
        this.deviceEventRepository = deviceEventRepository;
        this.policyLeaseService = policyLeaseService;
        this.deviceCommandService = deviceCommandService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** Result of a heartbeat returned to the DPC. */
    public record HeartbeatResult(PolicyLeaseService.SignedLease lease,
                                  List<DeviceCommandService.SignedCommand> commands) {
    }

    @Transactional
    public HeartbeatResult handle(UUID deviceId, HeartbeatInput input) {
        Instant now = clock.instant();
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ApiException(ErrorCode.DEVICE_NOT_ENROLLED, "Unknown device"));

        applyTelemetry(device, input, now);
        recordTamperSignals(device, input, now);
        device.setLastHeartbeatAt(now);
        deviceRepository.save(device);

        Optional<Contract> contract = contractRepository
                .findFirstByDeviceIdAndStatusIn(deviceId, LIVE_CONTRACT_STATUSES);

        Money amountDue = contract
                .map(c -> Money.of(c.getPrincipalBalance(), c.getCurrency()))
                .orElse(null);

        PolicyLeaseService.SignedLease lease = policyLeaseService.issue(device, contract.orElse(null), amountDue, now);

        List<DeviceCommandService.SignedCommand> commands = new ArrayList<>();
        for (var command : deviceCommandService.pendingFor(device)) {
            commands.add(deviceCommandService.markSentAndSign(command));
        }

        log.debug("Heartbeat device={} leaseKid={} commands={}", deviceId, lease.kid(), commands.size());
        return new HeartbeatResult(lease, commands);
    }

    private void applyTelemetry(Device device, HeartbeatInput input, Instant now) {
        if (input.batteryLevel() != null) {
            device.setBatteryLevel(input.batteryLevel());
        }
        if (input.osVersion() != null) {
            device.setOsVersion(input.osVersion());
        }
        if (input.dpcVersion() != null) {
            device.setDpcVersion(input.dpcVersion());
        }
        if (input.fcmToken() != null && !input.fcmToken().isBlank()) {
            device.setFcmToken(input.fcmToken());
        }
        if (input.latitude() != null && input.longitude() != null && device.isConsentLocation()) {
            device.setDeviceLatitude(input.latitude());
            device.setDeviceLongitude(input.longitude());
        }
        if (input.simIccidHash() != null) {
            device.setSimIccidHash(input.simIccidHash());
        }
        if (input.wallClockMillis() != null) {
            long skewMillis = Math.abs(now.toEpochMilli() - input.wallClockMillis());
            if (skewMillis > 600_000L) {
                recordEvent(device, DeviceEventType.CLOCK_TAMPER,
                        Map.of("skewMillis", skewMillis, "deviceWallClock", input.wallClockMillis()));
            }
        }
    }

    private void recordTamperSignals(Device device, HeartbeatInput input, Instant now) {
        if (Boolean.TRUE.equals(input.simChanged())) {
            recordEvent(device, DeviceEventType.SIM_CHANGED,
                    Map.of("simIccidHash", String.valueOf(input.simIccidHash())));
        }
        if (Boolean.TRUE.equals(input.debugEnabled())) {
            recordEvent(device, DeviceEventType.DEBUG_ENABLED, Map.of());
        }
        if (Boolean.TRUE.equals(input.adminRemovalAttempt())) {
            recordEvent(device, DeviceEventType.ADMIN_REMOVED_ATTEMPT, Map.of());
        }
    }

    private void recordEvent(Device device, DeviceEventType type, Map<String, Object> payload) {
        DeviceEvent event = new DeviceEvent();
        event.setId(UUID.randomUUID());
        event.setDevice(device);
        event.setEventType(type);
        event.setPayload(toJson(payload));
        deviceEventRepository.save(event);
    }

    /** Record an out-of-band device event reported directly by the DPC. */
    @Transactional
    public void reportEvent(UUID deviceId, DeviceEventType type, Map<String, Object> payload) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ApiException(ErrorCode.DEVICE_NOT_ENROLLED, "Unknown device"));
        recordEvent(device, type, payload == null ? Map.of() : payload);
    }

    /**
     * Return the current signed policy lease for a device without mutating any
     * state (used by {@code GET /api/v1/device/state}).
     */
    @Transactional(readOnly = true)
    public PolicyLeaseService.SignedLease currentState(UUID deviceId) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ApiException(ErrorCode.DEVICE_NOT_ENROLLED, "Unknown device"));
        Optional<Contract> contract = contractRepository
                .findFirstByDeviceIdAndStatusIn(deviceId, LIVE_CONTRACT_STATUSES);
        Money amountDue = contract
                .map(c -> Money.of(c.getPrincipalBalance(), c.getCurrency()))
                .orElse(null);
        return policyLeaseService.issue(device, contract.orElse(null), amountDue, clock.instant());
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to serialise device event");
        }
    }

    /**
     * Telemetry supplied by the DPC on each heartbeat. All fields are optional
     * so a device on a flaky link can send whatever it has.
     */
    public record HeartbeatInput(
            Integer batteryLevel,
            String osVersion,
            String dpcVersion,
            String fcmToken,
            java.math.BigDecimal latitude,
            java.math.BigDecimal longitude,
            String simIccidHash,
            Long wallClockMillis,
            Long elapsedRealtimeMillis,
            Integer bootCount,
            Boolean simChanged,
            Boolean debugEnabled,
            Boolean adminRemovalAttempt) {
    }
}
