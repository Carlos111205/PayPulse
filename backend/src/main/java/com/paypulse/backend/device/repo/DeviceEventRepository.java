package com.paypulse.backend.device.repo;

import com.paypulse.backend.device.domain.DeviceEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface DeviceEventRepository extends JpaRepository<DeviceEvent, UUID> {

    List<DeviceEvent> findByDeviceIdOrderByCreatedAtDesc(UUID deviceId);
}
