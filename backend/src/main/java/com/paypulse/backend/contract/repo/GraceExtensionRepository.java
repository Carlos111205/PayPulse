package com.paypulse.backend.contract.repo;

import com.paypulse.backend.contract.domain.GraceExtension;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface GraceExtensionRepository extends JpaRepository<GraceExtension, UUID> {

    List<GraceExtension> findByContractIdOrderByExpiresAtDesc(UUID contractId);
}
