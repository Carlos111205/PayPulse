-- =============================================================================
-- PayPulse :: V5 :: Indexes (partial, composite, trigram and FK indexes)
-- Target: PostgreSQL 16, database paypulse_core
-- =============================================================================

-- -----------------------------------------------------------------------------
-- Special / partial / composite indexes
-- -----------------------------------------------------------------------------
CREATE INDEX idx_contracts_active_next_due_date
    ON contracts (next_due_date)
    WHERE status = 'ACTIVE';

CREATE INDEX idx_devices_lock_status ON devices (lock_status);
CREATE INDEX idx_devices_last_heartbeat_at ON devices (last_heartbeat_at);

CREATE INDEX idx_installment_schedules_contract_status_due
    ON installment_schedules (contract_id, status, due_date);

CREATE INDEX idx_payment_transactions_contract_created
    ON payment_transactions (contract_id, created_at DESC);

-- Trigram indexes for fuzzy name / phone search.
CREATE INDEX idx_customers_full_name_trgm
    ON customers USING gin (full_name gin_trgm_ops);

CREATE INDEX idx_customers_phone_number_trgm
    ON customers USING gin (phone_number gin_trgm_ops);

-- -----------------------------------------------------------------------------
-- Foreign-key indexes (columns not already covered by a composite index)
-- -----------------------------------------------------------------------------
-- contracts
CREATE INDEX idx_contracts_device_id ON contracts (device_id);
CREATE INDEX idx_contracts_customer_id ON contracts (customer_id);
CREATE INDEX idx_contracts_agent_id ON contracts (agent_id);
CREATE INDEX idx_contracts_plan_id ON contracts (plan_id);

-- device_command_logs
CREATE INDEX idx_device_command_logs_device_id ON device_command_logs (device_id);

-- device_commands
CREATE INDEX idx_device_commands_device_id ON device_commands (device_id);

-- device_events
CREATE INDEX idx_device_events_device_id ON device_events (device_id);

-- refresh_tokens
CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens (user_id);
CREATE INDEX idx_refresh_tokens_replaced_by ON refresh_tokens (replaced_by);

-- enrollment_tokens
CREATE INDEX idx_enrollment_tokens_contract_id ON enrollment_tokens (contract_id);
CREATE INDEX idx_enrollment_tokens_device_id ON enrollment_tokens (device_id);

-- grace_extensions
CREATE INDEX idx_grace_extensions_contract_id ON grace_extensions (contract_id);
CREATE INDEX idx_grace_extensions_approved_by ON grace_extensions (approved_by);

-- agent_commissions
CREATE INDEX idx_agent_commissions_agent_id ON agent_commissions (agent_id);
CREATE INDEX idx_agent_commissions_contract_id ON agent_commissions (contract_id);

-- cash_receipts
CREATE INDEX idx_cash_receipts_agent_id ON cash_receipts (agent_id);
CREATE INDEX idx_cash_receipts_contract_id ON cash_receipts (contract_id);
