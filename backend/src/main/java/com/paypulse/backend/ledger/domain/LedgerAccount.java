package com.paypulse.backend.ledger.domain;

/**
 * Chart-of-accounts used by the append-only double-entry ledger.
 */
public enum LedgerAccount {
    RECEIVABLE,
    CASH,
    DEPOSIT,
    LATE_FEE,
    ADJUSTMENT
}
