-- =============================================================================
-- PayPulse :: V90 :: DEV-ONLY seed data
-- Target: PostgreSQL 16, database paypulse_core
--
-- This migration is intended for the DEV profile only. It is made idempotent by
-- using deterministic UUIDs plus ON CONFLICT DO NOTHING, and inserts rows in
-- dependency order so referential integrity is preserved.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- Users: 1 admin + 2 field agents
-- -----------------------------------------------------------------------------
INSERT INTO users (id, full_name, email, phone_number, password_hash, role, is_active)
VALUES
    ('00000000-0000-0000-0000-000000000001', 'System Admin', 'admin@paypulse.dev',
     '+263700000001', '$argon2id$v=19$m=65536,t=3,p=4$DEVPLACEHOLDER$DEVPLACEHOLDER', 'ADMIN', TRUE),
    ('00000000-0000-0000-0000-000000000002', 'Field Agent One', 'agent1@paypulse.dev',
     '+263700000002', '$argon2id$v=19$m=65536,t=3,p=4$DEVPLACEHOLDER$DEVPLACEHOLDER', 'FIELD_AGENT', TRUE),
    ('00000000-0000-0000-0000-000000000003', 'Field Agent Two', 'agent2@paypulse.dev',
     '+263700000003', '$argon2id$v=19$m=65536,t=3,p=4$DEVPLACEHOLDER$DEVPLACEHOLDER', 'FIELD_AGENT', TRUE)
ON CONFLICT (email) DO NOTHING;

-- -----------------------------------------------------------------------------
-- Financing plans
-- -----------------------------------------------------------------------------
INSERT INTO financing_plans (id, name, deposit_percent, markup_percent, term_installments, frequency, currency, active)
VALUES
    ('00000000-0000-0000-0000-0000000000a1', 'Starter 3-Month', 10.00, 15.00, 3,  'MONTHLY', 'USD', TRUE),
    ('00000000-0000-0000-0000-0000000000a2', 'Standard 6-Month', 20.00, 25.00, 6, 'MONTHLY', 'USD', TRUE),
    ('00000000-0000-0000-0000-0000000000a3', 'Lite Weekly',     15.00, 20.00, 12, 'WEEKLY',  'ZIG', TRUE)
ON CONFLICT (id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- Customers (25)
-- -----------------------------------------------------------------------------
INSERT INTO customers (
    id, full_name, national_id_number, national_id_blind_index,
    phone_number, alt_phone_number, residential_address, guarantor_name, guarantor_phone
)
SELECT
    ('11111111-1111-1111-1111-' || lpad(i::text, 12, '0'))::uuid,
    'Customer ' || i,
    'ENC::national_id::' || i,                 -- placeholder ciphertext (dev only)
    'blindidx::national_id::' || i,            -- deterministic HMAC blind index
    '+26377' || lpad(i::text, 7, '0'),
    NULL,
    'Harare, Zimbabwe, Stand ' || i,
    'Guarantor ' || i,
    '+26378' || lpad(i::text, 7, '0')
FROM generate_series(1, 25) AS i
ON CONFLICT (id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- Devices (25) with a spread of lock states
-- -----------------------------------------------------------------------------
INSERT INTO devices (
    id, imei_1, serial_number, device_model, manufacturer, lock_status,
    device_latitude, device_longitude, device_public_key, battery_level, os_version, consent_location
)
SELECT
    ('22222222-2222-2222-2222-' || lpad(i::text, 12, '0'))::uuid,
    '35' || lpad(i::text, 13, '0'),
    'SN-' || lpad(i::text, 8, '0'),
    'Tecno Spark 10',
    'Tecno',
    (ARRAY['PENDING_PROVISIONING', 'ACTIVE', 'WARNING', 'LOCKED', 'UNLOCKED_PERMANENT'])[1 + ((i - 1) % 5)],
    -17.820000 + (i * 0.001),
    31.050000 + (i * 0.001),
    'devpubkey::' || i,
    50 + (i % 50),
    'Android 13',
    TRUE
FROM generate_series(1, 25) AS i
ON CONFLICT (id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- Contracts (25) spanning all states, referencing the rows above
-- -----------------------------------------------------------------------------
INSERT INTO contracts (
    id, contract_reference, device_id, customer_id, agent_id, plan_id,
    currency, total_price, deposit_paid, principal_balance, installment_amount,
    repayment_frequency, markup_amount, financed_amount, status,
    next_due_date, consent_signed_at, consent_version
)
SELECT
    ('33333333-3333-3333-3333-' || lpad(i::text, 12, '0'))::uuid,
    'PP-2026-' || lpad(i::text, 5, '0'),
    ('22222222-2222-2222-2222-' || lpad(i::text, 12, '0'))::uuid,
    ('11111111-1111-1111-1111-' || lpad(i::text, 12, '0'))::uuid,
    CASE WHEN i % 2 = 0 THEN '00000000-0000-0000-0000-000000000002'::uuid
         ELSE '00000000-0000-0000-0000-000000000003'::uuid END,
    CASE WHEN i % 3 = 0 THEN '00000000-0000-0000-0000-0000000000a3'::uuid
         WHEN i % 2 = 0 THEN '00000000-0000-0000-0000-0000000000a2'::uuid
         ELSE '00000000-0000-0000-0000-0000000000a1'::uuid END,
    CASE WHEN i % 3 = 0 THEN 'ZIG' ELSE 'USD' END,
    500.00, 100.00, 400.00,
    CASE WHEN i % 3 = 0 THEN 33.33 ELSE 133.33 END,
    CASE WHEN i % 3 = 0 THEN 'WEEKLY' ELSE 'MONTHLY' END,
    75.00, 400.00,
    (ARRAY['PENDING_PROVISIONING', 'ACTIVE', 'WARNING', 'LOCKED', 'UNLOCKED_PERMANENT'])[1 + ((i - 1) % 5)],
    (CURRENT_DATE + (i % 30))::timestamptz,
    now(),
    'v1'
FROM generate_series(1, 25) AS i
ON CONFLICT (id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- Installment schedules: 3 installments per contract
-- -----------------------------------------------------------------------------
INSERT INTO installment_schedules (
    id, contract_id, installment_number, due_date, amount, amount_paid, status
)
SELECT
    ('44444444-4444-4444-4444-' || lpad((i * 100 + n)::text, 12, '0'))::uuid,
    ('33333333-3333-3333-3333-' || lpad(i::text, 12, '0'))::uuid,
    n,
    (CURRENT_DATE + (n * 30))::timestamptz,
    133.33,
    CASE WHEN n = 1 THEN 133.33 ELSE 0.00 END,
    CASE WHEN n = 1 THEN 'PAID' ELSE 'PENDING' END
FROM generate_series(1, 25) AS i
CROSS JOIN generate_series(1, 3) AS n
ON CONFLICT (id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- Ledger opening entries: receivable/cash disbursement + deposit, per contract
-- -----------------------------------------------------------------------------
INSERT INTO ledger_entries (
    id, contract_id, account, direction, amount, currency, ref_type, ref_id
)
SELECT
    ('55555555-5555-5555-5555-' || lpad((i * 10 + e.line_no)::text, 12, '0'))::uuid,
    ('33333333-3333-3333-3333-' || lpad(i::text, 12, '0'))::uuid,
    e.account,
    e.direction,
    e.amount,
    CASE WHEN i % 3 = 0 THEN 'ZIG' ELSE 'USD' END,
    'OPENING',
    ('33333333-3333-3333-3333-' || lpad(i::text, 12, '0'))::uuid
FROM generate_series(1, 25) AS i
CROSS JOIN (VALUES
    (1, 'RECEIVABLE', 'DEBIT',  400.00),
    (2, 'CASH',       'CREDIT', 400.00),
    (3, 'CASH',       'DEBIT',  100.00),
    (4, 'DEPOSIT',    'CREDIT', 100.00)
) AS e (line_no, account, direction, amount)
ON CONFLICT (id) DO NOTHING;
