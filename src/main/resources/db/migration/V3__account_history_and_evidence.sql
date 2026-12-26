ALTER TABLE transactions
    ADD COLUMN account_id VARCHAR(64),
    ADD COLUMN counterparty_id VARCHAR(64),
    ADD COLUMN external_id VARCHAR(96) UNIQUE,
    ADD COLUMN occurred_at TIMESTAMPTZ;

CREATE INDEX idx_transactions_account_time
    ON transactions (account_id, occurred_at DESC, id DESC)
    WHERE account_id IS NOT NULL;

ALTER TABLE risk_scores
    ADD COLUMN detector_version VARCHAR(32) NOT NULL DEFAULT 'rules-v1',
    ADD COLUMN rule_score INTEGER,
    ADD COLUMN statistical_score INTEGER;

CREATE TABLE risk_factors (
    risk_score_id BIGINT NOT NULL REFERENCES risk_scores (id),
    code VARCHAR(64) NOT NULL,
    detail VARCHAR(500) NOT NULL,
    points INTEGER NOT NULL CHECK (points BETWEEN 0 AND 100),
    PRIMARY KEY (risk_score_id, code)
);
