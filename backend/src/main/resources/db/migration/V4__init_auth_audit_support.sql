-- =============================================================================
-- PayPulse :: V4 :: Auth, audit, enrollment and agent settlement tables
-- Target: PostgreSQL 16, database paypulse_core
-- =============================================================================

-- -----------------------------------------------------------------------------
-- audit_logs (APPEND-ONLY; no UPDATE / DELETE grants)
-- -----------------------------------------------------------------------------
CREATE TABLE audit_logs (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id     UUID,
    actor_type   TEXT,
    action       TEXT        NOT NULL,
    entity_type  TEXT,
    entity_id    UUID,
    reason       TEXT,
    before_state JSONB,
    after_state  JSONB,
    request_id   TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE audit_logs IS 'APPEND-ONLY audit trail. No UPDATE or DELETE privileges are granted.';

-- -----------------------------------------------------------------------------
-- refresh_tokens
-- -----------------------------------------------------------------------------
CREATE TABLE refresh_tokens (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID        NOT NULL REFERENCES users (id),
    token_hash  TEXT        NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked     BOOLEAN     NOT NULL DEFAULT FALSE,
    replaced_by UUID        REFERENCES refresh_tokens (id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE refresh_tokens IS 'Rotating refresh tokens; token_hash is a one-way hash of the token.';

-- -----------------------------------------------------------------------------
-- enrollment_tokens
-- -----------------------------------------------------------------------------
CREATE TABLE enrollment_tokens (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    token_hash  TEXT        NOT NULL UNIQUE,
    contract_id UUID        NOT NULL REFERENCES contracts (id),
    device_id   UUID        REFERENCES devices (id),
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE enrollment_tokens IS 'Single-use tokens that bind a device to a contract during provisioning.';

-- -----------------------------------------------------------------------------
-- grace_extensions
-- -----------------------------------------------------------------------------
CREATE TABLE grace_extensions (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id UUID        NOT NULL REFERENCES contracts (id),
    reason      TEXT,
    approved_by UUID        REFERENCES users (id),
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE grace_extensions IS 'Approved grace period extensions granted to a contract.';

-- -----------------------------------------------------------------------------
-- agent_commissions
-- -----------------------------------------------------------------------------
CREATE TABLE agent_commissions (
    id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_id    UUID          NOT NULL REFERENCES users (id),
    contract_id UUID          NOT NULL REFERENCES contracts (id),
    amount      NUMERIC(12,2) NOT NULL DEFAULT 0,
    currency    TEXT          NOT NULL CHECK (currency IN ('USD', 'ZIG')),
    status      TEXT          NOT NULL DEFAULT 'PENDING'
                              CHECK (status IN ('PENDING', 'APPROVED', 'PAID', 'CANCELLED')),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

COMMENT ON TABLE agent_commissions IS 'Commission accruals owed to field agents per contract.';

-- -----------------------------------------------------------------------------
-- cash_receipts
-- -----------------------------------------------------------------------------
CREATE TABLE cash_receipts (
    id             UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_id       UUID          NOT NULL REFERENCES users (id),
    contract_id    UUID          NOT NULL REFERENCES contracts (id),
    amount         NUMERIC(12,2) NOT NULL DEFAULT 0,
    currency       TEXT          NOT NULL CHECK (currency IN ('USD', 'ZIG')),
    receipt_serial TEXT          NOT NULL UNIQUE,
    status         TEXT          NOT NULL DEFAULT 'PENDING'
                                 CHECK (status IN ('PENDING', 'RECONCILED', 'REVERSED')),
    reconciled_at  TIMESTAMPTZ,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);

COMMENT ON TABLE cash_receipts IS 'Cash collected in the field by agents, pending reconciliation.';
