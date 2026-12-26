package com.fawwaz.transactionmonitor.demo;

import com.fawwaz.transactionmonitor.domain.Alert;
import com.fawwaz.transactionmonitor.domain.Transaction;
import com.fawwaz.transactionmonitor.investigation.EvidenceTools;
import com.fawwaz.transactionmonitor.investigation.InvestigationService;
import com.fawwaz.transactionmonitor.investigation.InvestigationReport;
import com.fawwaz.transactionmonitor.investigation.InvestigationStore;
import com.fawwaz.transactionmonitor.repository.AlertRepository;
import com.fawwaz.transactionmonitor.risk.BehavioralDetector;
import com.fawwaz.transactionmonitor.risk.RiskEvidence;
import com.fawwaz.transactionmonitor.service.AccountHistory;
import com.fawwaz.transactionmonitor.service.TransactionService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
public class DemoService {
    public record Activity(Instant date, BigDecimal amount) {}

    public record Replay(String seed, long alertId, String account, String type, BigDecimal amount, Instant occurredAt,
                         int score, String level, String detector, String guidanceCorpus, List<Activity> history,
                         List<BehavioralDetector.Factor> factors, String model, Instant recordedAt,
                         InvestigationReport report, List<EvidenceTools.Item> evidence,
                         List<InvestigationStore.ToolEvent> toolEvents) {}

    private final TransactionService transactions;
    private final AlertRepository alerts;
    private final AccountHistory history;
    private final RiskEvidence evidence;
    private final InvestigationService investigations;

    public DemoService(TransactionService transactions, AlertRepository alerts, AccountHistory history,
                       RiskEvidence evidence, InvestigationService investigations) {
        this.transactions = transactions;
        this.alerts = alerts;
        this.history = history;
        this.evidence = evidence;
        this.investigations = investigations;
    }

    @Transactional
    public long submit() {
        for (Transaction txn : SeededCase.history()) transactions.ingest(txn);
        var subject = transactions.ingest(SeededCase.subject()).getTransaction();
        return alerts.findByTransaction_Id(subject.getId()).orElseThrow().getId();
    }

    @Transactional(readOnly = true)
    public Replay export(long alertId) {
        Alert alert = alerts.findById(alertId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Transaction txn = alert.getTransaction();
        if (!SeededCase.SUBJECT_ID.equals(txn.getExternalId()) || !SeededCase.ACCOUNT.equals(txn.getAccountId())
                || SeededCase.subject().getAmount().compareTo(txn.getAmount()) != 0
                || !SeededCase.EVENT_TIME.equals(txn.getOccurredAt())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Replay is available for the seeded case");
        }
        var run = investigations.latest(alertId);
        if (run == null || !run.run().complete()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Complete a live draft before exporting the replay");
        }
        var score = alert.getRiskScore();
        var activity = history.prior(txn).stream().map(row -> new Activity(row.getOccurredAt(), row.getAmount())).toList();
        return new Replay(SeededCase.SEED, alertId, txn.getAccountId(), txn.getType().name(), txn.getAmount(),
                txn.getOccurredAt(), score.getScore(), score.getRiskLevel().name(), score.getDetectorVersion(),
                EvidenceTools.CORPUS_VERSION, activity, evidence.find(score.getId()), run.run().model(),
                run.run().finishedAt(), run.report(), run.evidence(), run.events());
    }
}
