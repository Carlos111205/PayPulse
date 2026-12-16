-- =============================================================================
-- PayPulse :: V6 :: ShedLock table (distributed scheduler locking)
-- Target: PostgreSQL 16, database paypulse_core
--
-- Replaces the previous Redis-backed lock provider: scheduled jobs across
-- backend instances now coordinate through this table so each job runs once.
-- Column layout matches ShedLock's JdbcTemplateLockProvider defaults.
-- =============================================================================
CREATE TABLE IF NOT EXISTS shedlock (
    name       VARCHAR(64)  NOT NULL,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL,
    locked_by  VARCHAR(255) NOT NULL,
    CONSTRAINT pk_shedlock PRIMARY KEY (name)
);
