#!/usr/bin/env python3
"""Render the holdout precision–recall curves from the evaluation CSV."""

import argparse
from collections import Counter
import csv

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt


METHODS = (
    ("rules", "Existing rules", "#657494", "--"),
    ("standard", "Standard deviation", "#2a756b", "-."),
    ("robust", "Robust statistics", "#8a4719", ":"),
    ("isolation", "Isolation Forest", "#983b83", "--"),
    ("hybrid", "Rules + robust", "#234fc7", "-"),
)


def curve(rows, method):
    counts = Counter(int(row[method]) for row in rows)
    positives = Counter(int(row[method]) for row in rows if row["label"] == "1")
    total_positives = sum(positives.values())
    if total_positives == 0:
        raise ValueError("A precision–recall curve requires labelled positives")
    seen = hits = 0
    recall, precision = [0], [1]
    for cutoff in sorted(counts, reverse=True):
        seen += counts[cutoff]
        hits += positives[cutoff]
        recall.append(hits / total_positives)
        precision.append(hits / seen)
    return recall, precision, total_positives


def render(args):
    with open(args.csv, newline="", encoding="utf-8") as data:
        rows = list(csv.DictReader(data))
    figure, axis = plt.subplots(figsize=(8.8, 5.3), layout="constrained")
    for method, title, color, style in METHODS:
        recall, precision, positives = curve(rows, method)
        axis.step(recall, precision, where="pre", label=title, color=color, linewidth=2, linestyle=style)
    axis.axhline(positives / len(rows), color="#989fb2", linewidth=1, label="Label prevalence")
    axis.set(
        xlim=(0, 1), ylim=(0, 1.02), xlabel="Recall", ylabel="Precision",
        title=f"Synthetic holdout · {len(rows)} transactions, {positives} labelled anomalies",
    )
    axis.legend(loc="upper right", frameon=False)
    axis.grid(alpha=0.18)
    axis.spines[["top", "right"]].set_visible(False)
    figure.savefig(args.output, dpi=170)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--csv", default="docs/evaluation/holdout-scores.csv")
    parser.add_argument("--output", default="docs/evaluation/precision-recall.png")
    render(parser.parse_args())
