package com.fawwaz.transactionmonitor.web.mvc;

import com.fawwaz.transactionmonitor.domain.enums.AlertStatus;
import com.fawwaz.transactionmonitor.domain.enums.RiskLevel;
import com.fawwaz.transactionmonitor.repository.AlertRepository;
import com.fawwaz.transactionmonitor.repository.RiskScoreRepository;
import com.fawwaz.transactionmonitor.repository.TransactionRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import com.fawwaz.transactionmonitor.demo.DemoService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PostMapping;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Landing page: a small operational overview of the monitoring system —
 * totals, the open-alert workload, and how risk is distributed.
 */
@Controller
public class DashboardController {

    private final TransactionRepository transactionRepository;
    private final RiskScoreRepository riskScoreRepository;
    private final AlertRepository alertRepository;

    private final JdbcClient jdbc;
    private final DemoService demo;

    public DashboardController(JdbcClient jdbc, DemoService demo, TransactionRepository transactionRepository,
                               RiskScoreRepository riskScoreRepository,
                               AlertRepository alertRepository) {
        this.jdbc = jdbc;
        this.demo = demo;
        this.transactionRepository = transactionRepository;
        this.riskScoreRepository = riskScoreRepository;
        this.alertRepository = alertRepository;
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @PostMapping("/sample")
    public String sample() {
        demo.loadSample();
        return "redirect:/?samplePeriod=true";
    }

    @GetMapping("/")
    public String dashboard(@org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean samplePeriod, Model model) {
        long totalTransactions = transactionRepository.count();
        long totalAlerts = alertRepository.count();
        long openAlerts = alertRepository.countByStatus(AlertStatus.OPEN);

        // Ordered maps so the template renders them in a stable, meaningful order.
        Map<AlertStatus, Long> byStatus = new LinkedHashMap<>();
        for (AlertStatus s : AlertStatus.values()) {
            byStatus.put(s, alertRepository.countByStatus(s));
        }

        Map<RiskLevel, Long> byRisk = new LinkedHashMap<>();
        for (RiskLevel r : RiskLevel.values()) {
            byRisk.put(r, riskScoreRepository.countByRiskLevel(r));
        }

        boolean loaded = demo.sampleLoaded();
        boolean sampleWindow = loaded && samplePeriod;
        model.addAttribute("sampleLoaded", loaded);
        model.addAttribute("sampleWindow", sampleWindow);
        model.addAttribute("daily", jdbc.sql("""
                WITH latest AS (
                    SELECT (max(occurred_at) AT TIME ZONE 'UTC')::date AS last_day FROM transactions
                    WHERE NOT ? OR account_id LIKE 'LAB:%'
                )
                SELECT latest.last_day - i AS day, count(t.id) AS payments, count(a.id) AS alerts
                FROM latest CROSS JOIN generate_series(0,29) AS i
                LEFT JOIN transactions t ON t.occurred_at >= ((latest.last_day - i)::timestamp AT TIME ZONE 'UTC')
                    AND t.occurred_at < ((latest.last_day - i + 1)::timestamp AT TIME ZONE 'UTC')
                LEFT JOIN alerts a ON a.transaction_id = t.id
                WHERE latest.last_day IS NOT NULL GROUP BY 1 ORDER BY 1
                """).param(sampleWindow).query().listOfRows());
        model.addAttribute("totalTransactions", totalTransactions);
        model.addAttribute("totalAlerts", totalAlerts);
        model.addAttribute("openAlerts", openAlerts);
        model.addAttribute("underReview", byStatus.get(AlertStatus.UNDER_REVIEW));
        model.addAttribute("byStatus", byStatus);
        model.addAttribute("byRisk", byRisk);
        model.addAttribute("recentAlerts", alertRepository.findTop10ByOrderByCreatedAtDesc());
        return "dashboard";
    }
}
