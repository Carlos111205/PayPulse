package com.paypulse.backend.device.web;

import com.paypulse.backend.device.domain.DeviceEventType;
import com.paypulse.backend.device.service.DeviceCommandService;
import com.paypulse.backend.device.service.DeviceHeartbeatService;
import com.paypulse.backend.device.service.PolicyLeaseService;
import com.paypulse.backend.security.DevicePrincipal;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Device-facing API. Every endpoint here is authenticated by the device's
 * hardware-backed ECDSA signature over the canonical request (see
 * {@code DeviceSignatureFilter}); there is no bearer token on the device path.
 */
@RestController
@RequestMapping("/api/v1/device")
public class DeviceController {

    private final DeviceHeartbeatService heartbeatService;
    private final DeviceCommandService commandService;

    public DeviceController(DeviceHeartbeatService heartbeatService, DeviceCommandService commandService) {
        this.heartbeatService = heartbeatService;
        this.commandService = commandService;
    }

    /** Telemetry the DPC sends on each heartbeat. All fields optional. */
    public record HeartbeatRequest(
            Integer batteryLevel,
            String osVersion,
            String dpcVersion,
            String fcmToken,
            BigDecimal latitude,
            BigDecimal longitude,
            String simIccidHash,
            Long wallClockMillis,
            Long elapsedRealtimeMillis,
            Integer bootCount,
            Boolean simChanged,
            Boolean debugEnabled,
            Boolean adminRemovalAttempt) {
    }

    /** A signed lease plus any queued signed commands. */
    public record HeartbeatResponse(
            String kid,
            PolicyLeaseService.LeasePayload lease,
            String leaseJson,
            String leaseSignature,
            String leaseExpiresAt,
            List<DeviceCommandService.SignedCommand> commands) {
    }

    public record DeviceEventRequest(@NotNull DeviceEventType type, Map<String, Object> payload) {
    }

    @PostMapping("/heartbeat")
    public HeartbeatResponse heartbeat(@AuthenticationPrincipal DevicePrincipal principal,
                                       @RequestBody(required = false) HeartbeatRequest request) {
        HeartbeatRequest req = request == null ? new HeartbeatRequest(null, null, null, null, null, null, null,
                null, null, null, null, null, null) : request;
        DeviceHeartbeatService.HeartbeatResult result = heartbeatService.handle(principal.deviceId(),
                new DeviceHeartbeatService.HeartbeatInput(
                        req.batteryLevel(), req.osVersion(), req.dpcVersion(), req.fcmToken(),
                        req.latitude(), req.longitude(), req.simIccidHash(),
                        req.wallClockMillis(), req.elapsedRealtimeMillis(), req.bootCount(),
                        req.simChanged(), req.debugEnabled(), req.adminRemovalAttempt()));
        PolicyLeaseService.SignedLease lease = result.lease();
        return new HeartbeatResponse(
                lease.kid(), lease.payload(), lease.payloadJson(), lease.signature(),
                lease.expiresAt().toString(), result.commands());
    }

    @GetMapping("/state")
    public HeartbeatResponse state(@AuthenticationPrincipal DevicePrincipal principal) {
        PolicyLeaseService.SignedLease lease = heartbeatService.currentState(principal.deviceId());
        return new HeartbeatResponse(
                lease.kid(), lease.payload(), lease.payloadJson(), lease.signature(),
                lease.expiresAt().toString(), List.of());
    }

    @PostMapping("/commands/{commandId}/ack")
    public ResponseEntity<Void> acknowledge(@PathVariable String commandId) {
        commandService.acknowledge(commandId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/commands/{commandId}/fail")
    public ResponseEntity<Void> fail(@PathVariable String commandId) {
        commandService.fail(commandId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/events")
    public ResponseEntity<Void> reportEvent(@AuthenticationPrincipal DevicePrincipal principal,
                                            @RequestBody DeviceEventRequest request) {
        heartbeatService.reportEvent(principal.deviceId(), request.type(), request.payload());
        return ResponseEntity.noContent().build();
    }
}
