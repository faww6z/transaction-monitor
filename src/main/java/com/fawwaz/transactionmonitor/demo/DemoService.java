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
import org.springframework.jdbc.core.simple.JdbcClient;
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

    private final JdbcClient jdbc;

    public DemoService(JdbcClient jdbc, TransactionService transactions, AlertRepository alerts, AccountHistory history,
                       RiskEvidence evidence, InvestigationService investigations) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.alerts = alerts;
        this.history = history;
        this.evidence = evidence;
        this.investigations = investigations;
    }

    private static final String PREFIX = SeededCase.ACCOUNT + ":";

    public static boolean isDemo(Transaction txn) {
        return txn.getAccountId() != null && txn.getAccountId().startsWith(PREFIX)
                && (txn.getAccountId() + ":" + SeededCase.SUBJECT_ID).equals(txn.getExternalId());
    }

    // The colon separator is outside the public ingestion DTO's identifier alphabet.
    private static Transaction scoped(Transaction txn, String account) {
        txn.setAccountId(account);
        txn.setExternalId(account + ":" + txn.getExternalId());
        return txn;
    }

    private static boolean matches(Transaction row, Transaction seed, String account) {
        return account.equals(row.getAccountId())
                && (account + ":" + seed.getExternalId()).equals(row.getExternalId())
                && seed.getCounterpartyId().equals(row.getCounterpartyId())
                && seed.getType() == row.getType() && seed.getOccurredAt().equals(row.getOccurredAt())
                && seed.getAmount().compareTo(row.getAmount()) == 0
                && seed.getOldBalanceOrig().compareTo(row.getOldBalanceOrig()) == 0
                && seed.getNewBalanceOrig().compareTo(row.getNewBalanceOrig()) == 0
                && seed.getOldBalanceDest().compareTo(row.getOldBalanceDest()) == 0
                && seed.getNewBalanceDest().compareTo(row.getNewBalanceDest()) == 0;
    }

    public boolean sampleLoaded() {
        return alerts.findFirstByTransaction_AccountIdStartingWithOrderByIdDesc("LAB:").isPresent();
    }

    @Transactional
    public void loadSample() {
        alerts.lockDemo();
        if (sampleLoaded()) return;
        var random = new java.util.Random(728);
        for (int day = 0; day < 30; day++) {
            int volume = 9 + random.nextInt(16) + day / 3;
            for (int i = 0; i < volume; i++) {
                int account = random.nextInt(22);
                int amount = 70 + account * 36 + random.nextInt(240);
                if (i == 0 && day % 3 == 0) amount += 12000;
                else if (random.nextInt(19) == 0) amount *= 7;
                var time = SeededCase.EVENT_TIME.minusSeconds((29 - day) * 86400L + (volume - i) * 1200L);
                var txn = SeededCase.payment("LAB:" + day + ":" + i, "LAB:" + (1040 + account), time, amount);
                txn.setCounterpartyId("MER-" + (300 + random.nextInt(14)));
                if (i % 4 == 0) txn.setType(com.fawwaz.transactionmonitor.domain.enums.TransactionType.TRANSFER);
                transactions.ingest(txn);
            }
        }
    }

    @Transactional
    public long submit() {
        alerts.lockDemo();
        var current = alerts.findFirstByTransaction_AccountIdStartingWithOrderByIdDesc(PREFIX);
        if (current.isPresent() && !current.get().getStatus().next().isEmpty()) return current.get().getId();
        String account = PREFIX + java.util.UUID.randomUUID();
        jdbc.sql("INSERT INTO customers VALUES (?, 'Casey Ellis', 'Designer', 'Ontario', 'Standard')")
                .param(account).update();
        jdbc.sql("INSERT INTO accounts VALUES (?, ?, date '2022-06-01', 3200)")
                .params(account, account).update();
        for (Transaction txn : SeededCase.history()) transactions.ingest(scoped(txn, account));
        var subject = transactions.ingest(scoped(SeededCase.subject(), account)).getTransaction();
        return alerts.findByTransaction_Id(subject.getId()).orElseThrow().getId();
    }

    @Transactional(readOnly = true)
    public Replay export(long alertId) {
        Alert alert = alerts.findById(alertId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Transaction txn = alert.getTransaction();
        if (!isDemo(txn) || !matches(txn, SeededCase.subject(), txn.getAccountId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        var rows = history.prior(txn);
        var expected = SeededCase.history().reversed();
        if (rows.size() != expected.size() || !java.util.stream.IntStream.range(0, rows.size())
                .allMatch(i -> matches(rows.get(i), expected.get(i), txn.getAccountId()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Unexpected demo history");
        }
        var run = investigations.latest(alertId);
        if (run == null || !run.run().complete()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Complete a live draft before exporting the replay");
        }
        var score = alert.getRiskScore();
        var activity = rows.stream().map(row -> new Activity(row.getOccurredAt(), row.getAmount())).toList();
        return new Replay(SeededCase.SEED, alertId, txn.getAccountId(), txn.getType().name(), txn.getAmount(),
                txn.getOccurredAt(), score.getScore(), score.getRiskLevel().name(), score.getDetectorVersion(),
                EvidenceTools.CORPUS_VERSION, activity, evidence.find(score.getId()), run.run().model(),
                run.run().finishedAt(), run.report(), run.evidence(), run.events());
    }
}
