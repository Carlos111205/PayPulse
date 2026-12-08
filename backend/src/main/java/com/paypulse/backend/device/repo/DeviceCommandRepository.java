package com.paypulse.backend.device.repo;

import com.paypulse.backend.device.domain.CommandStatus;
import com.paypulse.backend.device.domain.DeviceCommand;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DeviceCommandRepository extends JpaRepository<DeviceCommand, UUID> {

    Optional<DeviceCommand> findByCommandId(String commandId);

    List<DeviceCommand> findByStatusAndExpiresAtBefore(CommandStatus status, Instant cutoff);

    List<DeviceCommand> findByStatusAndNextAttemptAtBefore(CommandStatus status, Instant cutoff);

    List<DeviceCommand> findByDeviceIdAndStatusOrderByIssuedAtAsc(UUID deviceId, CommandStatus status);

    List<DeviceCommand> findByDeviceIdOrderByIssuedAtDesc(UUID deviceId);
}
