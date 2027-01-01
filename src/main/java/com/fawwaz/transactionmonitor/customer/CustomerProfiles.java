package com.fawwaz.transactionmonitor.customer;

import com.fawwaz.transactionmonitor.domain.Transaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class CustomerProfiles {
    private final JdbcClient jdbc;

    public CustomerProfiles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> directory(String query, int page) {
        return jdbc.sql("""
                SELECT a.id, a.customer_id, c.display_name, c.review_tier, a.opened_on,
                       count(t.id) AS payments, max(t.occurred_at) AS last_seen,
                       count(l.id) FILTER (WHERE l.status IN ('OPEN','UNDER_REVIEW')) AS active
                  FROM accounts a LEFT JOIN customers c ON c.id = a.customer_id
                  JOIN transactions t ON t.account_id = a.id
                  LEFT JOIN alerts l ON l.transaction_id = t.id
                 WHERE strpos(lower(concat_ws(' ', c.display_name, c.id, a.id)), lower(?)) > 0
                 GROUP BY a.id, c.id
                 ORDER BY active DESC, last_seen DESC, a.id LIMIT 26 OFFSET ?
                """).params(query, 25L * page).query().listOfRows();
    }

    public Optional<Map<String, Object>> identity(String account) {
        return jdbc.sql("""
                SELECT a.id, a.customer_id, a.opened_on, a.expected_volume, c.display_name,
                       c.occupation, c.region, c.review_tier
                  FROM accounts a LEFT JOIN customers c ON c.id = a.customer_id
                 WHERE a.id = ? AND EXISTS (SELECT 1 FROM transactions WHERE account_id = a.id)
                """).param(account).query().listOfRows().stream().findFirst();
    }

    public List<String> linked(String customer) {
        if (customer == null) return List.of();
        return jdbc.sql("""
                SELECT id FROM accounts a WHERE customer_id = ?
                  AND EXISTS (SELECT 1 FROM transactions WHERE account_id = a.id) ORDER BY id
                """).param(customer).query(String.class).list();
    }

    private static final String WINDOW = """
            WITH anchor AS (SELECT max(occurred_at) AS cutoff FROM transactions WHERE account_id = ?),
            activity AS (
                SELECT t.* FROM transactions t, anchor
                 WHERE t.account_id = ? AND t.occurred_at > cutoff - interval '720 hours'
                   AND t.occurred_at <= cutoff
            )
            """;

    public Map<String, Object> summary(String account) {
        return jdbc.sql(WINDOW + """
                SELECT count(*) AS payments, sum(amount) AS volume,
                       avg(amount) FILTER (WHERE position IN ((n + 1) / 2, (n + 2) / 2)) AS median,
                       count(DISTINCT counterparty_id) AS parties,
                       to_char(max(occurred_at) AT TIME ZONE 'UTC','DD Mon YYYY, HH24:MI') AS cutoff
                  FROM (SELECT activity.*, row_number() OVER (ORDER BY amount) AS position,
                               count(*) OVER () AS n FROM activity) ranked
                """).params(account, account).query().singleRow();
    }

    public List<Map<String, Object>> recipients(String account) {
        return jdbc.sql(WINDOW + """
                SELECT counterparty_id AS recipient, count(*) AS payments, sum(amount) AS volume
                  FROM activity WHERE counterparty_id IS NOT NULL GROUP BY counterparty_id
                 ORDER BY payments DESC, volume DESC, recipient LIMIT 5
                """).params(account, account).query().listOfRows();
    }

    public List<Map<String, Object>> cases(String account) {
        return jdbc.sql("""
                SELECT l.id, l.status, s.score, t.amount, t.occurred_at AT TIME ZONE 'UTC' AS event_time
                  FROM transactions t JOIN alerts l ON l.transaction_id = t.id
                  JOIN risk_scores s ON s.id = l.risk_score_id
                 WHERE t.account_id = ? ORDER BY t.occurred_at DESC, t.id DESC LIMIT 10
                """).param(account).query().listOfRows();
    }

    // Case evidence must exclude later arrivals, including backdated transactions.
    public Map<String, Object> atEvent(Transaction txn) {
        return jdbc.sql("""
                SELECT count(*) AS payments, coalesce(sum(prior.amount),0) AS volume,
                       count(*) FILTER (WHERE prior.counterparty_id = subject.counterparty_id) AS previous
                  FROM transactions subject JOIN transactions prior
                    ON prior.account_id = subject.account_id AND prior.id < subject.id
                   AND prior.created_at <= subject.created_at
                   AND prior.occurred_at >= subject.occurred_at - interval '720 hours'
                   AND prior.occurred_at <= subject.occurred_at
                 WHERE subject.id = ?
                """).param(txn.getId()).query().singleRow();
    }
}
