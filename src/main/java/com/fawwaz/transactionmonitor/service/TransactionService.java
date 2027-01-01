package com.fawwaz.transactionmonitor.service;

import com.fawwaz.transactionmonitor.domain.RiskScore;
import com.fawwaz.transactionmonitor.domain.Transaction;
import com.fawwaz.transactionmonitor.domain.enums.RiskLevel;
import com.fawwaz.transactionmonitor.repository.RiskScoreRepository;
import com.fawwaz.transactionmonitor.repository.TransactionRepository;
import com.fawwaz.transactionmonitor.risk.BehavioralDetector;
import com.fawwaz.transactionmonitor.risk.RiskEngine;
import com.fawwaz.transactionmonitor.risk.RiskEvidence;
import com.fawwaz.transactionmonitor.risk.RiskResult;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
public class TransactionService {
    private final TransactionRepository transactionRepository;
    private final RiskScoreRepository riskScoreRepository;
    private final AlertService alertService;
    private final RiskEngine riskEngine;
    private final BehavioralDetector detector;
    private final AccountHistory history;
    private final RiskEvidence evidence;
    private final JdbcClient jdbc;

    public TransactionService(TransactionRepository transactionRepository, RiskScoreRepository riskScoreRepository,
                              AlertService alertService, RiskEngine riskEngine, BehavioralDetector detector,
                              AccountHistory history, RiskEvidence evidence, JdbcClient jdbc) {
        this.transactionRepository = transactionRepository;
        this.riskScoreRepository = riskScoreRepository;
        this.alertService = alertService;
        this.riskEngine = riskEngine;
        this.detector = detector;
        this.history = history;
        this.evidence = evidence;
        this.jdbc = jdbc;
    }

    @Transactional
    public RiskScore ingest(Transaction txn) {
        if (txn.getOccurredAt() != null) {
            txn.setOccurredAt(txn.getOccurredAt().truncatedTo(ChronoUnit.MICROS));
            if (txn.getOccurredAt().isAfter(txn.getCreatedAt())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Event time is in the future");
            }
        }

        if (txn.getExternalId() != null) {
            lock("transaction:" + txn.getExternalId());
            var replay = transactionRepository.findByExternalId(txn.getExternalId());
            if (replay.isPresent()) return existingScore(replay.get(), txn);
        }
        if (txn.getAccountId() != null) {
            lock("account:" + txn.getAccountId());
            jdbc.sql("INSERT INTO accounts(id) VALUES (?) ON CONFLICT DO NOTHING")
                    .param(txn.getAccountId()).update();
        }
        if (txn.getOccurredAt() == null) txn.setOccurredAt(txn.getCreatedAt().truncatedTo(ChronoUnit.MICROS));

        Transaction savedTxn = transactionRepository.save(txn);
        RiskResult rules = riskEngine.evaluate(savedTxn);
        BehavioralDetector.Result statistics = detector.evaluate(savedTxn, history.prior(savedTxn));
        int score = BehavioralDetector.hybridScore(rules.score(), statistics.score());

        RiskScore riskScore = new RiskScore();
        riskScore.setTransaction(savedTxn);
        riskScore.setScore(score);
        riskScore.setRiskLevel(riskEngine.levelFor(score));
        riskScore.setRuleScore(rules.score());
        riskScore.setStatisticalScore(statistics.score());
        riskScore.setTriggeredRules(String.join(",", rules.triggeredRules()));
        RiskScore savedScore = riskScoreRepository.save(riskScore);
        statistics.factors().forEach(factor -> evidence.save(savedScore.getId(), factor));

        if (savedScore.getRiskLevel() != RiskLevel.LOW) {
            alertService.createOpenAlert(savedTxn, savedScore);
        }
        return savedScore;
    }

    private RiskScore existingScore(Transaction existing, Transaction request) {
        boolean original = existing.getType() == request.getType()
                && existing.getAmount().compareTo(request.getAmount()) == 0
                && existing.getOldBalanceOrig().compareTo(request.getOldBalanceOrig()) == 0
                && existing.getNewBalanceOrig().compareTo(request.getNewBalanceOrig()) == 0
                && existing.getOldBalanceDest().compareTo(request.getOldBalanceDest()) == 0
                && existing.getNewBalanceDest().compareTo(request.getNewBalanceDest()) == 0
                && Objects.equals(existing.getAccountId(), request.getAccountId())
                && Objects.equals(existing.getCounterpartyId(), request.getCounterpartyId())
                && (request.getOccurredAt() == null || request.getOccurredAt().equals(existing.getOccurredAt()));
        if (!original) throw new ResponseStatusException(HttpStatus.CONFLICT, "External ID is already in use");
        return riskScoreRepository.findByTransaction_Id(existing.getId()).orElseThrow();
    }

    private void lock(String key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param(key).query((row, number) -> true).single();
    }
}
