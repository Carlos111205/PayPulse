-- =============================================================================
-- PayPulse :: V1 :: Extensions, base identity and reference tables
-- Target: PostgreSQL 16, database paypulse_core
-- =============================================================================

-- Extensions: pgcrypto for gen_random_uuid(), pg_trgm for fuzzy search.
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Shared trigger function that keeps updated_at fresh on mutable tables.
CREATE OR REPLACE FUNCTION set_updated_at()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END;
$$;

-- -----------------------------------------------------------------------------
-- users
-- -----------------------------------------------------------------------------
CREATE TABLE users (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    full_name     TEXT        NOT NULL,
    email         TEXT        NOT NULL UNIQUE,
    phone_number  TEXT,
    password_hash TEXT        NOT NULL,
    role          TEXT        NOT NULL CHECK (role IN ('ADMIN', 'FIELD_AGENT', 'FINANCE_OFFICER')),
    is_active     BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    version       BIGINT      NOT NULL DEFAULT 0
);

COMMENT ON TABLE  users IS 'Application users: admins, field agents and finance officers.';
COMMENT ON COLUMN users.password_hash IS 'Argon2id encoded password hash.';
COMMENT ON COLUMN users.version IS 'Optimistic-locking version counter.';

CREATE TRIGGER trg_users_set_updated_at
    BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- customers
-- -----------------------------------------------------------------------------
CREATE TABLE customers (
    id                      UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    full_name               TEXT        NOT NULL,
    national_id_number      TEXT        NOT NULL,
    national_id_blind_index TEXT        NOT NULL UNIQUE,
    phone_number            TEXT        NOT NULL,
    alt_phone_number        TEXT,
    residential_address     TEXT,
    guarantor_name          TEXT,
    guarantor_phone         TEXT,
    id_document_url         TEXT,
    selfie_url              TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    version                 BIGINT      NOT NULL DEFAULT 0
);

COMMENT ON TABLE  customers IS 'Loan customers / device end-users.';
COMMENT ON COLUMN customers.national_id_number IS 'AES-GCM envelope-encrypted national ID (ciphertext at rest).';
COMMENT ON COLUMN customers.national_id_blind_index IS 'Deterministic HMAC blind index enabling exact-match lookups without decrypting.';

CREATE TRIGGER trg_customers_set_updated_at
    BEFORE UPDATE ON customers
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- devices
-- -----------------------------------------------------------------------------
CREATE TABLE devices (
    id                     UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    imei_1                 TEXT         NOT NULL UNIQUE,
    imei_2                 TEXT,
    serial_number          TEXT         NOT NULL UNIQUE,
    device_model           TEXT,
    manufacturer           TEXT,
    fcm_token              TEXT,
    dpc_version            TEXT,
    lock_status            TEXT         NOT NULL DEFAULT 'PENDING_PROVISIONING'
                                        CHECK (lock_status IN ('PENDING_PROVISIONING', 'ACTIVE', 'WARNING', 'LOCKED', 'UNLOCKED_PERMANENT')),
    last_heartbeat_at      TIMESTAMPTZ,
    device_latitude        NUMERIC(9,6),
    device_longitude       NUMERIC(9,6),
    device_public_key      TEXT,
    attestation_summary    JSONB,
    temporary_unlock_until TIMESTAMPTZ,
    lock_reason            TEXT,
    battery_level          INT          CHECK (battery_level IS NULL OR battery_level BETWEEN 0 AND 100),
    os_version             TEXT,
    sim_iccid_hash         TEXT,
    consent_location       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version                BIGINT       NOT NULL DEFAULT 0
);

COMMENT ON TABLE  devices IS 'Financed devices managed through the Android DPC agent.';
COMMENT ON COLUMN devices.lock_status IS 'Current lock state of the device.';
COMMENT ON COLUMN devices.attestation_summary IS 'Summarised hardware attestation result (JSON).';

CREATE TRIGGER trg_devices_set_updated_at
    BEFORE UPDATE ON devices
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- financing_plans
-- -----------------------------------------------------------------------------
CREATE TABLE financing_plans (
    id                UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    name              TEXT          NOT NULL,
    deposit_percent   NUMERIC(5,2)  NOT NULL DEFAULT 0,
    markup_percent    NUMERIC(5,2)  NOT NULL DEFAULT 0,
    term_installments INT           NOT NULL CHECK (term_installments > 0),
    frequency         TEXT          NOT NULL CHECK (frequency IN ('DAILY', 'WEEKLY', 'BIWEEKLY', 'MONTHLY')),
    currency          TEXT          NOT NULL CHECK (currency IN ('USD', 'ZIG')),
    active            BOOLEAN       NOT NULL DEFAULT TRUE,
    version           BIGINT        NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now()
);

COMMENT ON TABLE  financing_plans IS 'Reusable financing term templates (terms versioned via version).';

CREATE TRIGGER trg_financing_plans_set_updated_at
    BEFORE UPDATE ON financing_plans
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
