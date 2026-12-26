package com.fawwaz.transactionmonitor.risk;

import com.fawwaz.transactionmonitor.domain.Transaction;
import org.springframework.stereotype.Component;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Component
public class BehavioralDetector {
    public static final int HISTORY_DAYS = 30;
    public static final int HISTORY_LIMIT = 200;
    private static final int MIN_HISTORY = 6;

    public record Factor(String code, String detail, int points) {}
    public record Result(int score, int standardScore, List<Factor> factors) {}

    public Result evaluate(Transaction transaction, List<Transaction> history) {
        if (transaction.getAccountId() == null) {
            return unavailable("Account identifier unavailable");
        }
        if (history.size() < MIN_HISTORY) {
            return unavailable("Only " + history.size() + " prior transactions in the 30-day window");
        }

        double[] amounts = history.stream().mapToDouble(row -> row.getAmount().doubleValue()).toArray();
        double typical = median(amounts);
        double medianDeviation = median(Arrays.stream(amounts).map(value -> Math.abs(value - typical)).toArray());
        double mean = Arrays.stream(amounts).average().orElseThrow();
        double variance = Arrays.stream(amounts).map(value -> Math.pow(value - mean, 2)).average().orElseThrow();
        double current = transaction.getAmount().doubleValue();
        double robustSpread = Math.max(1, Math.max(typical * 0.1, 1.4826 * medianDeviation));
        double standardSpread = Math.max(1, Math.max(mean * 0.1, Math.sqrt(variance)));
        double robustZ = (current - typical) / robustSpread;
        double standardZ = (current - mean) / standardSpread;

        var since = transaction.getOccurredAt().minus(1, ChronoUnit.DAYS);
        long recentCount = history.stream().filter(row -> !row.getOccurredAt().isBefore(since)).count();
        int amountPoints = amountPoints(robustZ);
        int velocityPoints = recentCount >= 5 ? 35 : recentCount >= 3 ? 15 : 0;

        List<Factor> factors = new ArrayList<>();
        factors.add(new Factor("ACCOUNT_AMOUNT",
                String.format(Locale.ROOT, "Amount %,.2f vs median %,.2f across %d prior transactions (30 days, limited to %d). Robust z-score %.1f.",
                        current, typical, history.size(), HISTORY_LIMIT, robustZ),
                amountPoints));
        factors.add(new Factor("ACCOUNT_VELOCITY",
                String.format(Locale.ROOT, "%d earlier %s in the previous 24 hours.",
                        recentCount, recentCount == 1 ? "transaction" : "transactions"), velocityPoints));
        return new Result(amountPoints + velocityPoints, amountPoints(standardZ) + velocityPoints, List.copyOf(factors));
    }

    public static int hybridScore(int ruleScore, int statisticalScore) {
        return Math.min(100, ruleScore + statisticalScore);
    }

    private static Result unavailable(String reason) {
        return new Result(0, 0, List.of(new Factor("HISTORY_UNAVAILABLE", reason, 0)));
    }

    private static int amountPoints(double deviation) {
        if (deviation >= 6) return 55;
        if (deviation >= 3) return 35;
        return 0;
    }

    private static double median(double[] amounts) {
        double[] sorted = amounts.clone();
        Arrays.sort(sorted);
        int middle = sorted.length / 2;
        return sorted.length % 2 == 0 ? (sorted[middle - 1] + sorted[middle]) / 2 : sorted[middle];
    }
}
