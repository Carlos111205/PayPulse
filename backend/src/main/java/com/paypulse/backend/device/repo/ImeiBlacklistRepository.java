package com.paypulse.backend.device.repo;

import com.paypulse.backend.device.domain.ImeiBlacklist;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface ImeiBlacklistRepository extends JpaRepository<ImeiBlacklist, UUID> {

    boolean existsByImei(String imei);
}
