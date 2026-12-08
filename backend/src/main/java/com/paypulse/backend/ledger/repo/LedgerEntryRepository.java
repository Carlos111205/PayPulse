package com.paypulse.backend.ledger.repo;

import com.paypulse.backend.ledger.domain.LedgerAccount;
import com.paypulse.backend.ledger.domain.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Repository
public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findByContractId(UUID contractId);

    @Query("select coalesce(sum(case when l.direction = 'DEBIT' then l.amount else -l.amount end),0) "
            + "from LedgerEntry l where l.contractId = :contractId and l.account = :account")
    BigDecimal sumSignedAmountByContractAndAccount(@Param("contractId") UUID contractId,
                                                   @Param("account") LedgerAccount account);
}
