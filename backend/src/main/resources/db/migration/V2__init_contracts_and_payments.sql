-- =============================================================================
-- PayPulse :: V2 :: Contracts, schedules, payments and double-entry ledger
-- Target: PostgreSQL 16, database paypulse_core
-- =============================================================================

-- -----------------------------------------------------------------------------
-- contracts
-- -----------------------------------------------------------------------------
CREATE TABLE contracts (
    id                  UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_reference  TEXT          NOT NULL UNIQUE,
    device_id           UUID          NOT NULL REFERENCES devices (id),
    customer_id         UUID          NOT NULL REFERENCES customers (id),
    agent_id            UUID          NOT NULL REFERENCES users (id),
    plan_id             UUID          REFERENCES financing_plans (id),
    currency            TEXT          NOT NULL CHECK (currency IN ('USD', 'ZIG')),
    total_price         NUMERIC(12,2) NOT NULL DEFAULT 0,
    deposit_paid        NUMERIC(12,2) NOT NULL DEFAULT 0,
    principal_balance   NUMERIC(12,2) NOT NULL DEFAULT 0,
    installment_amount  NUMERIC(12,2) NOT NULL DEFAULT 0,
    repayment_frequency TEXT          NOT NULL CHECK (repayment_frequency IN ('DAILY', 'WEEKLY', 'BIWEEKLY', 'MONTHLY')),
    markup_amount       NUMERIC(12,2) NOT NULL DEFAULT 0,
    financed_amount     NUMERIC(12,2) NOT NULL DEFAULT 0,
    grace_period_hours  INT           NOT NULL DEFAULT 24,
    max_extensions_used INT           NOT NULL DEFAULT 0,
    next_due_date       TIMESTAMPTZ,
    status              TEXT          NOT NULL CHECK (status IN ('PENDING_PROVISIONING', 'ACTIVE', 'WARNING', 'LOCKED', 'UNLOCKED_PERMANENT', 'CLOSED', 'DEFAULTED')),
    consent_signed_at   TIMESTAMPTZ,
    consent_version     TEXT,
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version             BIGINT        NOT NULL DEFAULT 0
);

COMMENT ON TABLE  contracts IS 'Device financing contracts linking a customer, device and financing plan.';
COMMENT ON COLUMN contracts.principal_balance IS 'Outstanding principal; reduced as payments are applied.';
COMMENT ON COLUMN contracts.grace_period_hours IS 'Grace window in hours before a late action is triggered.';

CREATE TRIGGER trg_contracts_set_updated_at
    BEFORE UPDATE ON contracts
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- installment_schedules
-- -----------------------------------------------------------------------------
CREATE TABLE installment_schedules (
    id                 UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id        UUID          NOT NULL REFERENCES contracts (id),
    installment_number INT           NOT NULL,
    due_date           TIMESTAMPTZ   NOT NULL,
    amount             NUMERIC(12,2) NOT NULL DEFAULT 0,
    amount_paid        NUMERIC(12,2) NOT NULL DEFAULT 0,
    status             TEXT          NOT NULL DEFAULT 'PENDING'
                                     CHECK (status IN ('PENDING', 'PARTIAL', 'PAID', 'OVERDUE')),
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version            BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uq_installment_contract_number UNIQUE (contract_id, installment_number)
);

COMMENT ON TABLE installment_schedules IS 'Per-contract installment plan rows generated from the financing plan.';

CREATE TRIGGER trg_installment_schedules_set_updated_at
    BEFORE UPDATE ON installment_schedules
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- payment_transactions
-- -----------------------------------------------------------------------------
CREATE TABLE payment_transactions (
    id                 UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id        UUID          NOT NULL REFERENCES contracts (id),
    amount             NUMERIC(12,2) NOT NULL DEFAULT 0,
    currency           TEXT          NOT NULL CHECK (currency IN ('USD', 'ZIG')),
    gateway            TEXT          NOT NULL,
    gateway_reference  TEXT          NOT NULL,
    status             TEXT          NOT NULL DEFAULT 'PENDING'
                                     CHECK (status IN ('PENDING', 'SUCCESS', 'FAILED', 'REVERSED')),
    payer_msisdn       TEXT,
    poll_url           TEXT,
    verified_via_poll  BOOLEAN       NOT NULL DEFAULT FALSE,
    receipt_number     TEXT,
    exchange_rate_used NUMERIC(18,8),
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version            BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uq_payment_gateway_reference UNIQUE (gateway, gateway_reference)
);

COMMENT ON TABLE  payment_transactions IS 'Inbound payment attempts via external gateways (EcoCash, etc.).';
COMMENT ON COLUMN payment_transactions.exchange_rate_used IS 'FX rate applied when settling a ZIG payment against a USD contract.';

CREATE TRIGGER trg_payment_transactions_set_updated_at
    BEFORE UPDATE ON payment_transactions
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- device_command_logs
-- -----------------------------------------------------------------------------
CREATE TABLE device_command_logs (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id       UUID        NOT NULL REFERENCES devices (id),
    command_id      TEXT        NOT NULL,
    command_type    TEXT        NOT NULL,
    payload         JSONB,
    delivery_status TEXT        NOT NULL DEFAULT 'PENDING'
                                CHECK (delivery_status IN ('PENDING', 'SENT', 'ACKED', 'FAILED', 'EXPIRED')),
    attempts        INT         NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    version         BIGINT      NOT NULL DEFAULT 0
);

COMMENT ON TABLE device_command_logs IS 'Append-style audit trail of commands delivered to a device.';

CREATE TRIGGER trg_device_command_logs_set_updated_at
    BEFORE UPDATE ON device_command_logs
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- ledger_entries (APPEND-ONLY double-entry ledger)
-- -----------------------------------------------------------------------------
CREATE TABLE ledger_entries (
    id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id UUID          NOT NULL REFERENCES contracts (id),
    account     TEXT          NOT NULL CHECK (account IN ('RECEIVABLE', 'CASH', 'DEPOSIT', 'LATE_FEE', 'ADJUSTMENT')),
    direction   TEXT          NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount      NUMERIC(12,2) NOT NULL,
    currency    TEXT          NOT NULL CHECK (currency IN ('USD', 'ZIG')),
    ref_type    TEXT,
    ref_id      UUID,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

COMMENT ON TABLE ledger_entries IS 'APPEND-ONLY double-entry ledger. Rows must never be updated or deleted.';

-- FK index on contracts (installment/payment composite indexes are declared in V5).
CREATE INDEX idx_ledger_entries_contract_id ON ledger_entries (contract_id);
