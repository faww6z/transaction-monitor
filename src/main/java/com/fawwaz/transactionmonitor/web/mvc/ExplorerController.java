package com.fawwaz.transactionmonitor.web.mvc;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Map;

@Controller
public class ExplorerController {
    private static final int SIZE = 25;
    private final JdbcClient jdbc;
    private final Map<?, ?> benchmark;

    public ExplorerController(JdbcClient jdbc, ObjectMapper json) throws IOException {
        this.jdbc = jdbc;
        var resource = new ClassPathResource("static/benchmarks/results.json");
        try (var input = resource.getInputStream()) {
            benchmark = json.readValue(input, Map.class);
        }
    }

    @GetMapping("/evaluation")
    public String evaluation(@RequestParam(defaultValue = "holdout") String period, Model model) {
        if (!period.equals("validation") && !period.equals("holdout")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        model.addAttribute("period", period);
        model.addAttribute("metrics", benchmark.get(period));
        model.addAttribute("count", benchmark.get(period + "Records"));
        return "evaluation";
    }

    @GetMapping("/transactions")
    public String transactions(@RequestParam(defaultValue = "") String q,
                               @RequestParam(defaultValue = "recent") String sort,
                               @RequestParam(defaultValue = "0") int page, Model model) {
        if (q.length() > 128) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        model.addAttribute("trend", q.isBlank() ? java.util.List.of() : jdbc.sql("""
                SELECT daily.*, greatest(1, max(total) OVER ()) AS peak
                FROM (SELECT (occurred_at AT TIME ZONE 'UTC')::date AS date,
                             count(*) AS payments, sum(amount) AS total
                      FROM transactions WHERE account_id = ? AND occurred_at IS NOT NULL
                      GROUP BY 1 ORDER BY 1 DESC LIMIT 14) daily
                ORDER BY date
                """).param(q.strip()).query().listOfRows());
        String order = switch (sort) {
            case "score" -> "s.score DESC";
            case "amount" -> "t.amount DESC";
            default -> "t.occurred_at DESC";
        };
        return list(model, false, q, sort, page, """
                SELECT t.id, t.account_id, t.counterparty_id, t.occurred_at, t.type, t.amount,
                       s.score, s.risk_level, a.id AS alert_id
                  FROM transactions t JOIN risk_scores s ON s.transaction_id = t.id
                  LEFT JOIN alerts a ON a.transaction_id = t.id
                 WHERE strpos(lower(concat_ws(' ', t.id, t.account_id, t.external_id, t.counterparty_id,
                                               t.type, s.risk_level)), lower(?)) > 0
                 ORDER BY %s, t.id DESC
                """.formatted(order));
    }

    @GetMapping("/audit")
    public String audit(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = "0") int page, Model model) {
        return list(model, true, q, "recent", page, """
                SELECT id, alert_id, actor, to_status, note, created_at, investigation_run_id, draft_disposition
                  FROM alert_events
                 WHERE strpos(lower(concat_ws(' ', alert_id, actor, to_status, note,
                                               investigation_run_id, draft_disposition)), lower(?)) > 0
                 ORDER BY id DESC
                """);
    }

    private String list(Model model, boolean audit, String q, String sort, int page, String sql) {
        if (page < 0 || q.length() > 128) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var rows = jdbc.sql(sql + " LIMIT ? OFFSET ?").params(q.strip(), SIZE + 1, (long) page * SIZE)
                .query().listOfRows();
        model.addAttribute("rows", rows.stream().limit(SIZE).toList());
        model.addAttribute("more", rows.size() > SIZE);
        model.addAttribute("page", page);
        model.addAttribute("audit", audit);
        model.addAttribute("path", audit ? "/audit" : "/transactions");
        model.addAttribute("sort", sort);
        model.addAttribute("q", q);
        return "explorer";
    }
}
