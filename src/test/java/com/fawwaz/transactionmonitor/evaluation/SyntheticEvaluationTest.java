package com.fawwaz.transactionmonitor.evaluation;

import com.fawwaz.transactionmonitor.config.RiskConfig;
import com.fawwaz.transactionmonitor.demo.SeededCase;
import com.fawwaz.transactionmonitor.domain.Transaction;
import com.fawwaz.transactionmonitor.domain.enums.TransactionType;
import com.fawwaz.transactionmonitor.risk.BehavioralDetector;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SyntheticEvaluationTest {
    private static final long SEED = 28041L;
    private static final Instant START = Instant.parse("2025-01-01T00:00:00Z");
    private static final int VALIDATION_DAY = 42;
    private static final int HOLDOUT_DAY = 66;
    private static final double REVIEW_RATE = 0.05;

    enum Method {
        RULES, STANDARD, ROBUST, HYBRID, ISOLATION
    }

    record Example(Transaction transaction, boolean positive, int day, String scenario) {}
    record Score(Example example, int rules, int standard, int robust, int hybrid, int isolation, long ruleNs, long combinedNs) {}
    record Metrics(int reviewed, int tp, int fp, int tn, int fn, double precision, double recall, double f1,
                   double falsePositiveRate, double averagePrecision, double alertsPerThousand) {}

    @Test
    void evaluate() throws IOException {
        var scores = score(examples());
        var validation = scores.stream().filter(score ->
                score.example().day() >= VALIDATION_DAY && score.example().day() < HOLDOUT_DAY).toList();
        var holdout = scores.stream().filter(score -> score.example().day() >= HOLDOUT_DAY).toList();
        var validationResults = metrics(validation, REVIEW_RATE);
        var holdoutResults = metrics(holdout, REVIEW_RATE);
        var deployed = thresholdMetrics(holdout, 40);

        assertTrue(holdoutResults.get(Method.ISOLATION).tp() == 13);
        assertTrue(holdout.stream().allMatch(row -> row.isolation() > 0));
        assertTrue(validation.stream().anyMatch(s -> s.example().positive()));
        assertTrue(holdout.stream().anyMatch(s -> s.example().positive()));
        assertTrue(holdoutResults.values().stream().map(Metrics::reviewed).distinct().count() == 1);
        assertTrue(holdoutResults.values().stream().allMatch(m -> m.tp() + m.tn() + m.fp() + m.fn() == holdout.size()));

        String output = System.getProperty("evaluation.output");
        if (output == null) return;

        var path = Path.of(output);
        Files.createDirectories(path);
        var results = Map.ofEntries(
                Map.entry("seed", SEED), Map.entry("reviewRate", REVIEW_RATE), Map.entry("records", scores.size()),
                Map.entry("validationRecords", validation.size()), Map.entry("holdoutRecords", holdout.size()),
                Map.entry("holdoutPositives", holdout.stream().filter(s -> s.example().positive()).count()),
                Map.entry("validation", validationResults), Map.entry("holdout", holdoutResults),
                Map.entry("fixedScore40Holdout", deployed),
                Map.entry("holdoutRuleScoringMicros", latency(holdout, true)),
                Map.entry("holdoutCombinedScoringMicros", latency(holdout, false)));
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(path.resolve("results.json").toFile(), results);
        try (var csv = Files.newBufferedWriter(path.resolve("holdout-scores.csv"))) {
            csv.write("event_time,scenario,label,rules,standard,robust,hybrid,isolation\n");
            for (Score s : holdout) {
                csv.write(String.join(",", s.example().transaction().getOccurredAt().toString(), s.example().scenario(),
                        s.example().positive() ? "1" : "0", String.valueOf(s.rules()), String.valueOf(s.standard()),
                        String.valueOf(s.robust()), String.valueOf(s.hybrid()), String.valueOf(s.isolation())) + "\n");
            }
        }
    }

    private static List<Example> examples() {
        Random random = new Random(SEED);
        List<Example> examples = new ArrayList<>();
        for (int day = 0; day < 90; day++) {
            for (int account = 0; account < 30; account++) {
                int regularSpend = 65 + account * 31;
                if (random.nextDouble() < 0.15) continue;
                Instant time = START.plus(day, ChronoUnit.DAYS).plusSeconds(account * 1800L);
                String name = "BENCH-" + account;
                double draw = random.nextDouble();
                if (draw < 0.016) {
                    for (int index = 0; index < 6; index++) {
                        boolean target = index == 5;
                        add(examples, name, time.plusSeconds(index * 50L), day, regularSpend + random.nextInt(200),
                                target, target ? "unusual_batch" : "preceding_activity", false, false);
                    }
                } else if (draw < 0.034) {
                    add(examples, name, time, day, regularSpend * (6 + random.nextInt(7)), true,
                            "unusual_amount", random.nextBoolean(), false);
                } else if (draw < 0.045) {
                    add(examples, name, time, day, 11_000 + random.nextInt(10_000), true,
                            "high_amount_and_mismatch", true, true);
                } else if (draw < 0.063) {
                    add(examples, name, time, day, regularSpend * (4 + random.nextInt(13)), false,
                            "legitimate_large_purchase", random.nextBoolean(), false);
                } else if (draw < 0.082) {
                    for (int index = 0; index < 6; index++) {
                        add(examples, name, time.plusSeconds(index * 80L), day, regularSpend, false,
                                "legitimate_batch", false, false);
                    }
                } else {
                    var spend = Math.max(5, (int) ((0.65 + random.nextDouble() * 0.75) * regularSpend));
                    add(examples, name, time, day, spend, false, "routine", random.nextInt(12) == 0, false);
                }
            }
        }
        examples.sort(Comparator.comparing(example -> example.transaction().getOccurredAt()));
        return examples;
    }

    private static void add(List<Example> examples, String account, Instant time, int day, int amount, boolean label,
                            String scenario, boolean transfer, boolean mismatch) {
        var transaction = SeededCase.payment("bench-" + examples.size(), account, time, amount);
        if (transfer) transaction.setType(TransactionType.TRANSFER);
        if (mismatch) transaction.setNewBalanceDest(transaction.getNewBalanceDest().add(BigDecimal.TEN));
        examples.add(new Example(transaction, label, day, scenario));
    }

    private static List<Score> score(List<Example> examples) {
        var rules = new RiskConfig().riskEngine();
        var detector = new BehavioralDetector();
        Map<String, List<Transaction>> histories = new HashMap<>();
        List<Score> scores = new ArrayList<>();
        var training = new ArrayList<double[]>();
        IsolationForest forest = null;
        for (Example example : examples) {
            var transaction = example.transaction();
            var history = histories.computeIfAbsent(transaction.getAccountId(), ignored -> new ArrayList<>());
            long start = System.nanoTime();
            int rule = rules.evaluate(transaction).score();
            long afterRules = System.nanoTime();
            Instant minimum = transaction.getOccurredAt().minus(BehavioralDetector.HISTORY_DAYS, ChronoUnit.DAYS);
            var earlier = history.reversed().stream().filter(t -> !t.getOccurredAt().isBefore(minimum))
                    .limit(BehavioralDetector.HISTORY_LIMIT).toList();
            var statistics = detector.evaluate(transaction, earlier);
            int combined = BehavioralDetector.hybridScore(rule, statistics.score());
            long combinedNs = System.nanoTime() - start;
            double amount = transaction.getAmount().doubleValue();
            double typical = earlier.stream().mapToDouble(t -> t.getAmount().doubleValue()).average().orElse(amount);
            long recent = earlier.stream().filter(t -> !t.getOccurredAt().isBefore(
                    transaction.getOccurredAt().minusSeconds(86400))).count();
            double[] features = {Math.log1p(amount), amount / Math.max(1, typical), recent, rule};
            if (example.day() < VALIDATION_DAY) training.add(features);
            else if (forest == null) forest = new IsolationForest(training, SEED);
            scores.add(new Score(example, rule, statistics.standardScore(), statistics.score(), combined,
                    forest == null ? 0 : forest.rank(features), afterRules - start, combinedNs));
            history.add(transaction);
        }
        return scores;
    }

    private static Map<Method, Metrics> metrics(List<Score> scores, double budget) {
        var results = new EnumMap<Method, Metrics>(Method.class);
        for (Method method : Method.values()) {
            var ordered = ordered(scores, method);
            results.put(method, evaluate(ordered, (int) Math.floor(scores.size() * budget), method));
        }
        return results;
    }

    private static Map<Method, Metrics> thresholdMetrics(List<Score> scores, int threshold) {
        var results = new EnumMap<Method, Metrics>(Method.class);
        for (Method method : Method.values()) {
            var ordered = ordered(scores, method);
            if (method == Method.ISOLATION) continue; // No deployed threshold for the offline ranker.
            int reviewed = (int) ordered.stream().filter(row -> value(method).applyAsInt(row) >= threshold).count();
            results.put(method, evaluate(ordered, reviewed, method));
        }
        return results;
    }

    private static List<Score> ordered(List<Score> scores, Method method) {
        return scores.stream().sorted(Comparator.comparingInt(value(method)).reversed()
                .thenComparing(row -> row.example().transaction().getOccurredAt())).toList();
    }

    private static ToIntFunction<Score> value(Method method) {
        return switch (method) {
            case RULES -> Score::rules;
            case STANDARD -> Score::standard;
            case ROBUST -> Score::robust;
            case HYBRID -> Score::hybrid;
            case ISOLATION -> Score::isolation;
        };
    }

    private static Metrics evaluate(List<Score> ordered, int reviewed, Method method) {
        int positives = (int) ordered.stream().filter(s -> s.example().positive()).count();
        int tp = (int) ordered.stream().limit(reviewed).filter(s -> s.example().positive()).count();
        int fp = reviewed - tp;
        int fn = positives - tp;
        int tn = ordered.size() - positives - fp;
        double precision = ratio(tp, reviewed);
        double recall = ratio(tp, positives);
        return new Metrics(reviewed, tp, fp, tn, fn, precision, recall,
                ratio(2 * precision * recall, precision + recall), ratio(fp, fp + tn),
                averagePrecision(ordered, positives, value(method)), 1000 * ratio(reviewed, ordered.size()));
    }

    private static double averagePrecision(List<Score> ordered, int positives, ToIntFunction<Score> score) {
        double ap = 0;
        int processed = 0;
        int hits = 0;
        while (processed < ordered.size()) {
            int cutoff = score.applyAsInt(ordered.get(processed));
            int groupHits = 0;
            while (processed < ordered.size() && score.applyAsInt(ordered.get(processed)) == cutoff) {
                if (ordered.get(processed).example().positive()) groupHits++;
                processed++;
            }
            hits += groupHits;
            ap += ratio(groupHits, positives) * ratio(hits, processed);
        }
        return ap;
    }

    private static Map<String, Double> latency(List<Score> scores, boolean rules) {
        var values = scores.stream().mapToLong(rules ? Score::ruleNs : Score::combinedNs).sorted().toArray();
        return Map.of("p50", values[(values.length - 1) / 2] / 1000.0,
                "p95", values[(int) Math.ceil(values.length * .95) - 1] / 1000.0);
    }

    private static double ratio(double numerator, double denominator) {
        return denominator == 0 ? 0 : numerator / denominator;
    }
}
