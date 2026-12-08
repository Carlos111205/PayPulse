package com.paypulse.backend.payment.repo;

import com.paypulse.backend.payment.domain.CashReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface CashReceiptRepository extends JpaRepository<CashReceipt, UUID> {
}
