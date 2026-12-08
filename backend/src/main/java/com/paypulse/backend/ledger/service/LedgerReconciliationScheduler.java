package com.paypulse.backend.ledger.service;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodic distributed-locked trigger for {@link LedgerReconciliationService}.
 */
@Component
public class LedgerReconciliationScheduler {

    private final LedgerReconciliationService reconciliationService;

    public LedgerReconciliationScheduler(LedgerReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @Scheduled(cron = "0 */15 * * * *", zone = "UTC")
    @SchedulerLock(name = "ledger-reconciliation", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    public void run() {
        reconciliationService.reconcileAll();
    }
}
