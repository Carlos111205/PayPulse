-- =============================================================================
-- PayPulse :: V3 :: Device operations, messaging and gateway plumbing
-- Target: PostgreSQL 16, database paypulse_core
-- =============================================================================

-- -----------------------------------------------------------------------------
-- exchange_rates
-- -----------------------------------------------------------------------------
CREATE TABLE exchange_rates (
    id             UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    rate_date      DATE          NOT NULL,
    source         TEXT          NOT NULL,
    base_currency  TEXT          NOT NULL CHECK (base_currency IN ('USD', 'ZIG')),
    quote_currency TEXT          NOT NULL CHECK (quote_currency IN ('USD', 'ZIG')),
    rate           NUMERIC(18,8) NOT NULL CHECK (rate > 0),
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_exchange_rate UNIQUE (rate_date, source, base_currency, quote_currency)
);

COMMENT ON TABLE exchange_rates IS 'Daily FX rates used to settle cross-currency payments.';

-- -----------------------------------------------------------------------------
-- device_commands
-- -----------------------------------------------------------------------------
CREATE TABLE device_commands (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    command_id      TEXT        NOT NULL UNIQUE,
    device_id       UUID        NOT NULL REFERENCES devices (id),
    type            TEXT        NOT NULL,
    payload         JSONB,
    status          TEXT        NOT NULL DEFAULT 'PENDING'
                                CHECK (status IN ('PENDING', 'SENT', 'ACKED', 'EXPIRED', 'FAILED')),
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    expires_at      TIMESTAMPTZ,
    issued_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    acked_at        TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE device_commands IS 'Queued commands for devices (lock, unlock, wipe, etc.).';

CREATE TRIGGER trg_device_commands_set_updated_at
    BEFORE UPDATE ON device_commands
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- device_events
-- -----------------------------------------------------------------------------
CREATE TABLE device_events (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id  UUID        NOT NULL REFERENCES devices (id),
    event_type TEXT        NOT NULL CHECK (event_type IN ('CLOCK_TAMPER', 'SIM_CHANGED', 'DEBUG_ENABLED', 'ADMIN_REMOVED_ATTEMPT', 'OFFLINE_SELF_LOCK', 'LOW_BATTERY')),
    payload    JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE device_events IS 'Security/lifecycle events reported by devices.';

-- -----------------------------------------------------------------------------
-- outbox_events
-- -----------------------------------------------------------------------------
CREATE TABLE outbox_events (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type  TEXT        NOT NULL,
    aggregate_id    UUID        NOT NULL,
    event_type      TEXT        NOT NULL,
    payload         JSONB,
    status          TEXT        NOT NULL DEFAULT 'PENDING'
                                CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED', 'DEAD_LETTER')),
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    published_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE outbox_events IS 'Transactional outbox for reliable domain event publication.';

CREATE TRIGGER trg_outbox_events_set_updated_at
    BEFORE UPDATE ON outbox_events
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- webhook_events
-- -----------------------------------------------------------------------------
CREATE TABLE webhook_events (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    source          TEXT        NOT NULL,
    raw_payload     JSONB,
    signature_valid BOOLEAN     NOT NULL DEFAULT FALSE,
    processed       BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE webhook_events IS 'Raw inbound webhook payloads retained for audit and replay.';

-- -----------------------------------------------------------------------------
-- notification_log
-- -----------------------------------------------------------------------------
CREATE TABLE notification_log (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    subject_type  TEXT,
    subject_id    UUID,
    channel       TEXT        NOT NULL CHECK (channel IN ('SMS', 'PUSH')),
    template_code TEXT,
    language      TEXT,
    status        TEXT        NOT NULL DEFAULT 'PENDING',
    provider_ref  TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE notification_log IS 'Log of outbound SMS/PUSH notifications and delivery status.';

-- -----------------------------------------------------------------------------
-- imei_blacklist
-- -----------------------------------------------------------------------------
CREATE TABLE imei_blacklist (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    imei       TEXT        NOT NULL UNIQUE,
    reason     TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE imei_blacklist IS 'Blacklisted IMEIs that may not be enrolled or financed.';
