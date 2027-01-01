-- Run only on a fresh synthetic demo after Load sample data.
SELECT json_agg(row_to_json(x) ORDER BY x.time DESC, x.id DESC)
FROM (
    SELECT t.id, t.account_id AS account, t.counterparty_id AS party, t.amount::text AS amount,
           t.occurred_at AS time, t.type, a.id AS alert, r.score,
           (SELECT string_agg(f.detail, ' ' ORDER BY f.code)
            FROM risk_factors f WHERE f.risk_score_id = a.risk_score_id) AS evidence
    FROM transactions t JOIN risk_scores r ON r.transaction_id = t.id
    LEFT JOIN alerts a ON a.transaction_id = t.id
    WHERE t.account_id LIKE 'LAB:%' AND t.external_id LIKE 'LAB:%'
) x;
