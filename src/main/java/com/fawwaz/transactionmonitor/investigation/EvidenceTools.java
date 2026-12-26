package com.fawwaz.transactionmonitor.investigation;

import com.fawwaz.transactionmonitor.domain.Alert;
import com.fawwaz.transactionmonitor.domain.Transaction;
import com.fawwaz.transactionmonitor.repository.AlertRepository;
import com.fawwaz.transactionmonitor.risk.RiskEvidence;
import com.fawwaz.transactionmonitor.service.AccountHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
public class EvidenceTools {
    public record Item(String id, String title, String detail, String sourceUrl, LocalDate retrievedOn) {
        public Item(String id, String title, String detail) {
            this(id, title, detail, null, null);
        }
    }

    public static final String CORPUS_VERSION = "fintrac-2026-12-26-v2";
    private static final LocalDate RETRIEVED = LocalDate.of(2026, 12, 26);
    private static final List<Item> GUIDANCE = List.of(
            new Item("G1", "FINTRAC · Reporting suspicious transactions · Facts, context and indicators",
                    "Assess the transaction using the facts, surrounding context, and relevant indicators taken together.",
                    "https://fintrac-canafe.canada.ca/guidance-directives/transaction-operation/str-dod/str-dod-eng",
                    RETRIEVED),
            new Item("G2", "FINTRAC · Money laundering and terrorist financing indicators · Financial entities",
                    "A client's activity and information obtained while getting to know the client can inform whether deeper assessment is warranted.",
                    "https://fintrac-canafe.canada.ca/guidance-directives/transaction-operation/indicators-indicateurs/fin_mltf-eng",
                    RETRIEVED),
            new Item("G3", "FINTRAC · Ongoing monitoring requirements",
                    "Ongoing monitoring includes assessing whether activity is consistent with client information and its risk assessment.",
                    "https://fintrac-canafe.canada.ca/guidance-directives/client-clientele/omr-eng", RETRIEVED));

    private final AccountHistory history;
    private final RiskEvidence evidence;
    private final AlertRepository alerts;

    public EvidenceTools(AccountHistory history, RiskEvidence evidence, AlertRepository alerts) {
        this.history = history;
        this.evidence = evidence;
        this.alerts = alerts;
    }

    @Transactional(readOnly = true)
    public List<Item> read(String tool, Alert alert) {
        Transaction txn = alert.getTransaction();
        return switch (tool) {
            case "get_transaction" -> List.of(new Item("T1", "Flagged transaction", formatTransaction(txn)));
            case "get_account_history" -> List.of(historyItem(txn));
            case "get_risk_factors" -> riskItems(alert);
            case "get_related_alerts" -> List.of(relatedItem(txn));
            case "retrieve_guidance" -> guidanceFor(alert);
            default -> throw new IllegalArgumentException("Unknown tool");
        };
    }

    // Always include assessment context. Match the other notes to the available signals.
    private List<Item> guidanceFor(Alert alert) {
        var score = alert.getRiskScore();
        boolean account = alert.getTransaction().getAccountId() != null;
        boolean rules = !score.getTriggeredRules().isBlank();
        return GUIDANCE.stream().filter(item -> switch (item.id()) {
            case "G1" -> true;
            case "G2" -> rules;
            case "G3" -> account;
            default -> false;
        }).toList();
    }

    private Item historyItem(Transaction txn) {
        var prior = history.prior(txn);
        String samples = prior.stream().limit(8).map(this::formatTransaction).collect(Collectors.joining("\n"));
        return new Item("H1", "Prior account activity",
                prior.isEmpty() ? "No prior activity was available when scored."
                        : prior.size() + " prior transactions available in the scored window. Latest sample:\n" + samples);
    }

    private List<Item> riskItems(Alert alert) {
        var score = alert.getRiskScore();
        var items = new java.util.ArrayList<Item>();
        items.add(new Item("R0", "Detection result",
                "Priority " + score.getScore() + " / 100 (" + score.getRiskLevel() + "), detector "
                        + score.getDetectorVersion() + ". Triggered rules: "
                        + (score.getTriggeredRules().isBlank() ? "none" : score.getTriggeredRules()) + "."));
        evidence.find(score.getId()).forEach(factor ->
                items.add(new Item("R-" + factor.code(), factor.code(), factor.detail() + " Points: " + factor.points())));
        return List.copyOf(items);
    }

    private Item relatedItem(Transaction txn) {
        var prior = history.prior(txn).stream().limit(25).map(Transaction::getId).toList();
        var rows = prior.isEmpty() ? List.<Alert>of() : alerts.findTop8ByTransaction_IdInOrderByCreatedAtDesc(prior);
        String detail = rows.isEmpty() ? "No prior alerts found among the latest 25 eligible transactions."
                : rows.stream().map(row -> "Alert " + row.getId() + ", transaction "
                        + row.getTransaction().getId() + ", priority " + row.getRiskScore().getScore())
                        .collect(Collectors.joining("\n"));
        return new Item("A1", "Related alerts for this account", detail);
    }

    private String formatTransaction(Transaction transaction) {
        var time = transaction.getOccurredAt() == null ? transaction.getCreatedAt() : transaction.getOccurredAt();
        return String.format(Locale.ROOT, "Transaction %d · %s · %s · amount %s",
                transaction.getId(), time, transaction.getType(), transaction.getAmount().toPlainString());
    }
}
