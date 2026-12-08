package com.paypulse.backend.device.repo;

import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.LockStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DeviceRepository extends JpaRepository<Device, UUID> {

    Optional<Device> findByImei1(String imei1);

    Optional<Device> findBySerialNumber(String serialNumber);

    List<Device> findByLockStatus(LockStatus lockStatus);

    List<Device> findByLastHeartbeatAtBefore(Instant cutoff);
}
