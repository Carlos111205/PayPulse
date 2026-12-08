package com.paypulse.backend.admin.web;

import com.paypulse.backend.ledger.service.LedgerReconciliationService;
import com.paypulse.backend.payment.service.PaymentPollScheduler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Operator endpoints to trigger ledger reconciliation or pending-payment
 * polling on demand (ADMIN only).
 */
@RestController
@RequestMapping("/api/v1/admin/reconciliation")
public class AdminReconciliationController {

    private final LedgerReconciliationService ledgerReconciliationService;
    private final PaymentPollScheduler paymentPollScheduler;

    public AdminReconciliationController(LedgerReconciliationService ledgerReconciliationService,
                                         PaymentPollScheduler paymentPollScheduler) {
        this.ledgerReconciliationService = ledgerReconciliationService;
        this.paymentPollScheduler = paymentPollScheduler;
    }

    @PostMapping("/ledger")
    public LedgerReconciliationService.ReconciliationResult reconcileLedger() {
        return ledgerReconciliationService.reconcileAll();
    }

    @PostMapping("/payments")
    public Map<String, Integer> pollPendingPayments() {
        int confirmed = paymentPollScheduler.pollPendingPayments();
        return Map.of("confirmed", confirmed);
    }
}
