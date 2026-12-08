package com.paypulse.backend.contract.repo;

import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.domain.InstallmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface InstallmentScheduleRepository extends JpaRepository<InstallmentSchedule, UUID> {

    List<InstallmentSchedule> findByContractIdOrderByInstallmentNumberAsc(UUID contractId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from InstallmentSchedule s where s.contract.id = :contractId and s.status in :statuses")
    List<InstallmentSchedule> findByContractIdAndStatuses(@Param("contractId") UUID contractId,
                                                          @Param("statuses") Collection<InstallmentStatus> statuses);
}
