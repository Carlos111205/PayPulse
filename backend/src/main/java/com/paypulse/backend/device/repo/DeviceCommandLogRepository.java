package com.paypulse.backend.device.repo;

import com.paypulse.backend.device.domain.DeviceCommandLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface DeviceCommandLogRepository extends JpaRepository<DeviceCommandLog, UUID> {
}
