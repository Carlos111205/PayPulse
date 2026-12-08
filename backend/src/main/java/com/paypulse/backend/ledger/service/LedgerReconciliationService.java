package com.paypulse.backend.ledger.service;

import com.paypulse.backend.audit.domain.AuditLog;
import com.paypulse.backend.audit.repo.AuditLogRepository;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.repo.ContractRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Verifies the "money is sacred" invariant across all contracts: every
 * contract's {@code principalBalance} must match its append-only double-entry
 * ledger {@code RECEIVABLE} balance.
 */
@Service
public class LedgerReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(LedgerReconciliationService.class);
    private static final int PAGE_SIZE = 200;

    private final ContractRepository contractRepository;
    private final LedgerService ledgerService;
    private final AuditLogRepository auditLogRepository;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public LedgerReconciliationService(ContractRepository contractRepository,
                                       LedgerService ledgerService,
                                       AuditLogRepository auditLogRepository,
                                       MeterRegistry meterRegistry,
                                       Clock clock) {
        this.contractRepository = contractRepository;
        this.ledgerService = ledgerService;
        this.auditLogRepository = auditLogRepository;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    public record Mismatch(UUID contractId, String contractReference,
                           BigDecimal contractBalance, BigDecimal ledgerBalance, String currency) {
    }

    public record ReconciliationResult(int checkedContracts, int mismatchCount,
                                       List<Mismatch> mismatches, Instant checkedAt) {
    }

    @Transactional
    public ReconciliationResult reconcileAll() {
        Instant now = clock.instant();
        int checked = 0;
        List<Mismatch> mismatches = new ArrayList<>();

        int pageIndex = 0;
        Page<Contract> page;
        do {
            page = contractRepository.findAll(PageRequest.of(pageIndex, PAGE_SIZE));
            for (Contract contract : page.getContent()) {
                checked++;
                BigDecimal contractBalance = contract.getPrincipalBalance() == null
                        ? BigDecimal.ZERO : contract.getPrincipalBalance();
                BigDecimal ledgerBalance = ledgerService.receivableOwed(contract).amount();
                if (contractBalance.compareTo(ledgerBalance) != 0) {
                    Mismatch mismatch = new Mismatch(
                            contract.getId(),
                            contract.getContractReference(),
                            contractBalance,
                            ledgerBalance,
                            contract.getCurrency().isoCode());
                    mismatches.add(mismatch);
                    recordMismatchAudit(mismatch);
                    log.error("Ledger reconciliation mismatch on contract {}: principal_balance={} ledger={}",
                            contract.getContractReference(), contractBalance, ledgerBalance);
                }
            }
            pageIndex++;
        } while (page.hasNext());

        meterRegistry.counter("paypulse.reconciliation.runs").increment();
        meterRegistry.counter("paypulse.reconciliation.checked").increment(checked);
        if (!mismatches.isEmpty()) {
            meterRegistry.counter("paypulse.reconciliation.mismatches").increment(mismatches.size());
        } else {
            log.debug("Ledger reconciliation passed across {} contract(s)", checked);
        }

        return new ReconciliationResult(checked, mismatches.size(), List.copyOf(mismatches), now);
    }

    private void recordMismatchAudit(Mismatch mismatch) {
        AuditLog audit = new AuditLog();
        audit.setId(UUID.randomUUID());
        audit.setActorType("SYSTEM");
        audit.setAction("LEDGER_RECONCILIATION_MISMATCH");
        audit.setEntityType("CONTRACT");
        audit.setEntityId(mismatch.contractId());
        audit.setReason("Contract principal_balance differs from ledger RECEIVABLE balance");
        audit.setBeforeState("{\"principalBalance\":\"" + mismatch.contractBalance().toPlainString() + "\"}");
        audit.setAfterState("{\"ledgerReceivable\":\"" + mismatch.ledgerBalance().toPlainString()
                + "\",\"currency\":\"" + mismatch.currency() + "\"}");
        auditLogRepository.save(audit);
    }
}
