package com.paypulse.backend.contract.repo;

import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ContractRepository extends JpaRepository<Contract, UUID>, JpaSpecificationExecutor<Contract> {

    Optional<Contract> findByContractReference(String contractReference);

    List<Contract> findByCustomerId(UUID customerId);

    Optional<Contract> findFirstByDeviceIdAndStatusIn(UUID deviceId, Collection<ContractStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Contract c where c.id = :id")
    Optional<Contract> findByIdForUpdate(@Param("id") UUID id);

    @Query("select c from Contract c where c.status = 'ACTIVE' and c.nextDueDate <= :now")
    List<Contract> findActiveDueBefore(@Param("now") Instant now, Pageable pageable);

    @Query("select c from Contract c where c.status in :statuses and c.nextDueDate <= :now")
    List<Contract> findDueBeforeByStatuses(@Param("statuses") Collection<ContractStatus> statuses,
                                           @Param("now") Instant now,
                                           Pageable pageable);

    @Query("select c from Contract c join fetch c.customer join fetch c.device")
    List<Contract> findAllWithCustomerAndDevice();
}
