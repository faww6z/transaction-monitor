package com.fawwaz.transactionmonitor.service;

import com.fawwaz.transactionmonitor.domain.Transaction;
import com.fawwaz.transactionmonitor.repository.TransactionRepository;
import com.fawwaz.transactionmonitor.risk.BehavioralDetector;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class AccountHistory {
    private final TransactionRepository transactions;

    public AccountHistory(TransactionRepository transactions) {
        this.transactions = transactions;
    }

    public List<Transaction> prior(Transaction transaction) {
        if (transaction.getAccountId() == null || transaction.getOccurredAt() == null) return List.of();

        return transactions.findPriorAccountActivity(transaction.getAccountId(), transaction.getCreatedAt(),
                transaction.getOccurredAt().minus(BehavioralDetector.HISTORY_DAYS, ChronoUnit.DAYS),
                transaction.getOccurredAt(), transaction.getId(), PageRequest.of(0, BehavioralDetector.HISTORY_LIMIT));
    }
}
