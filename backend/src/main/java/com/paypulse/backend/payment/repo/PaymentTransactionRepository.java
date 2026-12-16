package com.paypulse.backend.payment.repo;

import com.paypulse.backend.payment.domain.PaymentStatus;
import com.paypulse.backend.payment.domain.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {

    Optional<PaymentTransaction> findByGatewayAndGatewayReference(String gateway, String gatewayReference);

    Optional<PaymentTransaction> findFirstByGatewayAndPollUrlContaining(String gateway, String fragment);

    boolean existsByGatewayAndGatewayReference(String gateway, String gatewayReference);

    List<PaymentTransaction> findTop100ByStatusOrderByCreatedAtAsc(PaymentStatus status);

    List<PaymentTransaction> findByContractIdOrderByCreatedAtDesc(UUID contractId);
}
