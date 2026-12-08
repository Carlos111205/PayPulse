# ADR 0004 — Append-Only Double-Entry Ledger

- **Status:** Accepted

## Context

PayPulse manages financed device balances in **USD and ZiG (`ZIG` → ISO 4217 `ZWG`)** with a
payment allocation waterfall. A single mutable `balance` column is unsafe: it can drift, it hides
how a balance was reached, and it cannot be independently reconciled. For a system that locks
devices based on money owed, balance integrity is a hard requirement. We need an auditable,
self-checking model of the money.

## Decision

Use an **append-only double-entry ledger**:

- **`ledger_entries`** with:
  - `account ∈ { RECEIVABLE, CASH, DEPOSIT, LATE_FEE, ADJUSTMENT }`
  - `direction ∈ { DEBIT, CREDIT }`
  - plus `amount`, `currency` (USD / `ZIG`), `contract`, `reference`, `created_at`, `actor`.
- Entries are **immutable**; corrections are new **`ADJUSTMENT`** entries, never edits or deletes.
- Balances are **derived** from the ledger — never written directly.
- **Invariant:** `principal_balance` must equal the **ledger-derived balance**.
- A **reconciliation job** recomputes ledger-derived balances and asserts the invariant, alerting
  on any mismatch.

Illustrative posting for a payment:

```
DEBIT  CASH         +amount
CREDIT RECEIVABLE   +amount      (allocated via waterfall: oldest overdue → current → prepayment)
DEBIT  RECEIVABLE   (late fee, if any) ... CREDIT LATE_FEE
```

## Consequences

**Positive**
- **Auditable**: every balance change has an immutable, explainable entry.
- **Reconcilable**: a job can independently prove `principal_balance == ledger-derived balance`.
- Corrections are traceable (adjustments), supporting dispute handling and compliance.
- Naturally supports multi-currency (USD / `ZIG`) and the allocation waterfall.

**Negative / risks**
- More write volume and more complex queries than a mutable balance column; balances must be
  computed or maintained via derived/materialised views.
- Requires discipline: any code path that touches money must go through the ledger; a single
  bypass risks the invariant, which is exactly why the reconciliation job exists.
- Currency conversion requires a **rate snapshot** to remain reproducible over time (recorded at
  posting).
