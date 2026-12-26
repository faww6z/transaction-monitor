package com.fawwaz.transactionmonitor.demo;

import com.fawwaz.transactionmonitor.domain.Transaction;
import com.fawwaz.transactionmonitor.domain.enums.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.IntStream;

public final class SeededCase {
    public static final String SEED = "portfolio-case-v1";
    public static final String ACCOUNT = "SYN-1042";
    public static final String SUBJECT_ID = SEED + "-subject";
    public static final Instant EVENT_TIME = Instant.parse("2025-05-02T14:15:00Z");
    private static final List<Integer> AMOUNTS = List.of(90, 160, 220, 140, 260, 105, 185, 145, 250, 180, 115, 195);

    private SeededCase() {}

    public static List<Transaction> history() {
        return IntStream.range(0, AMOUNTS.size()).mapToObj(index ->
                payment(SEED + "-" + index, ACCOUNT, EVENT_TIME.minus(AMOUNTS.size() - index, ChronoUnit.DAYS),
                        AMOUNTS.get(index))).toList();
    }

    public static Transaction subject() {
        return payment(SUBJECT_ID, ACCOUNT, EVENT_TIME, 1800);
    }

    public static Transaction payment(String id, String account, Instant time, int amount) {
        var value = BigDecimal.valueOf(amount);
        var transaction = new Transaction();
        transaction.setType(TransactionType.PAYMENT);
        transaction.setAmount(value);
        transaction.setOldBalanceOrig(BigDecimal.valueOf(100_000));
        transaction.setNewBalanceOrig(transaction.getOldBalanceOrig().subtract(value));
        transaction.setOldBalanceDest(BigDecimal.valueOf(1_000));
        transaction.setNewBalanceDest(transaction.getOldBalanceDest().add(value));
        transaction.setExternalId(id);
        transaction.setAccountId(account);
        transaction.setCounterpartyId("SYN-MERCHANT");
        transaction.setOccurredAt(time);
        return transaction;
    }
}
