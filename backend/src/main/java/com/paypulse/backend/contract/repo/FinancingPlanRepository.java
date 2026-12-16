package com.paypulse.backend.contract.repo;

import com.paypulse.backend.contract.domain.FinancingPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface FinancingPlanRepository extends JpaRepository<FinancingPlan, UUID> {

    List<FinancingPlan> findByActiveTrue();
}
