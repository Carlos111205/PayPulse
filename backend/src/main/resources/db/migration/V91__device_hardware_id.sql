-- =============================================================================
-- PayPulse :: V91 :: Optional Android hardware identifier binding on devices
-- =============================================================================
ALTER TABLE devices
    ADD COLUMN IF NOT EXISTS hardware_id TEXT;

CREATE INDEX IF NOT EXISTS idx_devices_hardware_id
    ON devices (hardware_id)
    WHERE hardware_id IS NOT NULL;
