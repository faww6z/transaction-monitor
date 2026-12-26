package com.fawwaz.transactionmonitor.evaluation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Offline anomaly ranking baseline. No labels or online updates. */
final class IsolationForest {
    private static final int SAMPLE = 256;
    private final List<Tree> trees = new ArrayList<>();

    private interface Tree {
        double path(double[] point);
    }

    IsolationForest(List<double[]> training, long seed) {
        if (training.size() < SAMPLE) throw new IllegalArgumentException("Insufficient training data");
        var random = new Random(seed);
        var pool = new ArrayList<>(training);
        for (int i = 0; i < 100; i++) {
            Collections.shuffle(pool, random);
            trees.add(build(pool.subList(0, SAMPLE), 8, random));
        }
    }

    private Tree build(List<double[]> rows, int depth, Random random) {
        if (depth > 0 && rows.size() > 1) {
            List<Integer> axes = new ArrayList<>();
            for (int i = 0; i < rows.getFirst().length; i++) axes.add(i);
            Collections.shuffle(axes, random);
            for (int axis : axes) {
                var stats = rows.stream().mapToDouble(row -> row[axis]).summaryStatistics();
                if (stats.getMin() == stats.getMax()) continue;
                double split = random.nextDouble(stats.getMin(), stats.getMax());
                var left = new ArrayList<double[]>();
                var right = new ArrayList<double[]>();
                for (var row : rows) (row[axis] <= split ? left : right).add(row);
                Tree low = build(left, depth - 1, random);
                Tree high = build(right, depth - 1, random);
                return point -> 1 + (point[axis] <= split ? low : high).path(point);
            }
        }
        double residual = expectedPath(rows.size());
        return point -> residual;
    }

    private static double expectedPath(int size) {
        double length = 0;
        for (int i = 2; i <= size; i++) length += 2.0 / i;
        return length;
    }

    int rank(double[] point) {
        double mean = trees.stream().mapToDouble(tree -> tree.path(point)).average().orElseThrow();
        return (int) Math.round(1_000_000 * Math.pow(2, -mean / expectedPath(SAMPLE)));
    }
}
