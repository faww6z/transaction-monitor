CREATE INDEX idx_transactions_counterparty_time
    ON transactions (counterparty_id, occurred_at DESC)
    WHERE counterparty_id IS NOT NULL;
