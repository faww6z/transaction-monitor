package com.fawwaz.transactionmonitor.web.mvc;

import com.fawwaz.transactionmonitor.demo.SeededCase;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

@Controller
public class NetworkController {
    private final JdbcClient jdbc;

    public NetworkController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/network")
    public String network(@RequestParam(defaultValue = "") String account,
                          @RequestParam(defaultValue = "30") int days,
                          @RequestParam(defaultValue = "0") String minimum, Model model) {
        if (account.length() > 64 || !List.of(7, 30, 90).contains(days)
                || !minimum.matches("[0-9]{1,17}([.][0-9]{1,2})?")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid network filters");
        }
        String focus = account.isBlank() ? jdbc.sql("""
                SELECT account_id FROM transactions
                WHERE account_id IS NOT NULL AND counterparty_id IS NOT NULL AND occurred_at IS NOT NULL
                GROUP BY account_id ORDER BY count(DISTINCT counterparty_id) DESC, max(occurred_at) DESC, account_id
                LIMIT 1
                """).query(String.class).optional().orElse("") : account.strip();
        model.addAttribute("focus", focus);
        model.addAttribute("days", days);
        model.addAttribute("minimum", minimum);

        // Never traverse a shared placeholder into a different replay of the seeded case.
        var rows = jdbc.sql("""
                WITH anchor AS (
                    SELECT max(occurred_at) AS until FROM transactions WHERE account_id = :focus
                ), eligible AS NOT MATERIALIZED (
                    SELECT t.*, until FROM transactions t CROSS JOIN anchor
                    WHERE occurred_at BETWEEN until - :days * interval '24 hours' AND until
                      AND amount >= :minimum AND account_id IS NOT NULL AND counterparty_id IS NOT NULL
                      AND (account_id = :focus OR (:expand AND NOT starts_with(account_id, :prefix)))
                ), parties AS (
                    SELECT counterparty_id FROM eligible WHERE account_id = :focus
                    GROUP BY counterparty_id ORDER BY sum(amount) DESC, counterparty_id LIMIT 5
                ), connected AS (
                    SELECT e.* FROM eligible e JOIN parties USING (counterparty_id)
                ), peers AS (
                    SELECT account_id FROM connected WHERE account_id <> :focus
                    GROUP BY account_id
                    ORDER BY count(DISTINCT counterparty_id) DESC, sum(amount) DESC, account_id LIMIT 4
                ), ranked AS (
                    SELECT c.*, row_number() OVER (PARTITION BY account_id, counterparty_id
                        ORDER BY occurred_at DESC, id DESC) AS position
                    FROM connected c WHERE account_id = :focus OR account_id IN (SELECT account_id FROM peers)
                )
                SELECT r.id, r.account_id, r.counterparty_id, r.amount, r.type, a.id AS alert_id,
                       r.occurred_at AT TIME ZONE 'UTC' AS event_time, r.until AT TIME ZONE 'UTC' AS cutoff
                FROM ranked r LEFT JOIN alerts a ON a.transaction_id = r.id
                WHERE r.position <= 20 ORDER BY r.occurred_at DESC, r.id DESC
                """).param("focus", focus).param("minimum", new BigDecimal(minimum)).param("days", days)
                .param("prefix", SeededCase.ACCOUNT + ":").param("expand", !focus.startsWith(SeededCase.ACCOUNT + ":"))
                .query().listOfRows();
        model.addAttribute("rows", rows);
        return "network";
    }
}
