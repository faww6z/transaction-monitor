# Detection and investigation evaluation

The seeded generator creates 2,676 synthetic transactions across 30 accounts. It includes routine activity, legitimate high-value purchases and bursts, and three anomaly families. The final 24-day period contains 687 transactions and 23 labelled anomalies. Earlier days provide history, and days 42–65 form the validation period. Labels do not enter the detector. Review decisions are separate from these synthetic labels.

```sh
./mvnw -Dtest=SyntheticEvaluationTest -Devaluation.output=docs/evaluation test
```

[Machine-readable results](results.json) · [Holdout scores](holdout-scores.csv)

## Holdout at the same review capacity

The review budget is 5% of each period, rounded down. For tied priorities, earlier event time ranks first. Average precision groups score ties and summarizes the precision–recall curve without assigning different priorities to identical scores.

| Method | True positives | False positives | True negatives | Missed labels | Precision | Recall | F1 | False-positive rate | Average precision |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Existing rules | 5 | 29 | 635 | 18 | 14.7% | 21.7% | 0.175 | 4.37% | 0.246 |
| Mean, standard deviation and velocity | 15 | 19 | 645 | 8 | 44.1% | 65.2% | 0.526 | 2.86% | 0.405 |
| Median, median absolute deviation and velocity | 16 | 18 | 646 | 7 | 47.1% | 69.6% | 0.561 | 2.71% | 0.467 |
| Isolation Forest | 13 | 21 | 643 | 10 | 38.2% | 56.5% | 0.456 | 3.16% | 0.501 |
| Rules plus robust statistics | 16 | 18 | 646 | 7 | 47.1% | 69.6% | 0.561 | 2.71% | 0.500 |

Each method gets 34 reviews in the table, or about 49.5 per 1,000 transactions. At the application’s fixed threshold of 40, the hybrid would surface 28 alerts and 14 labelled anomalies. The rules baseline would surface 7 alerts and 5 labelled anomalies. The fixed threshold comparison therefore represents different analyst workloads. The hybrid matched robust statistics at the shared budget and improved overall ranking on this holdout.

The offline Isolation Forest fits 100 trees on samples of 256 records from days 0–41. Features are log amount, amount relative to prior mean, 24-hour activity count and rule score. The model stays frozen for validation and holdout. Shorter isolation paths rank higher. CSV ranks are scaled by one million for sorting and have no deployed cutoff. The forest found fewer labels at the shared budget despite similar average precision. The live application retains the explainable hybrid detector.

Latency in `results.json` reports median and p95 feature/scoring time in a local Java process. It includes in-memory history selection for the combined path. Database, HTTP and Ollama time are measured separately. None of these timings are production capacity estimates.

![Precision–recall curves on the synthetic holdout](precision-recall.png)

With Matplotlib installed, rerender the curves with `python3 scripts/plot_evaluation.py`. The steps group identical scores.

## Investigation verification

The local smoke test checks authenticated intake, duplicate handling, the seeded alert, a live Ollama run, nonempty tool events, known citation IDs and an analyst audit event. Review report quality by checking whether each observation is factual and its cited evidence supports it, whether interpretation is separate, and whether uncertainty covers missing customer context. Source notes are educational and must be read in context.

The published fixture came from a `qwen3:1.7b` run on an 8 GB Apple M2. The smoke check observed the draft in about 45 seconds from submission, verified the four logged evidence reads, and confirmed a cited FINTRAC source and an analyst's draft acceptance in the audit record. The model chose to retrieve account history. The application matched both displayed observations to the corresponding evidence text. This is a single-case integration result, not a population estimate of model reliability. [Recorded synthetic case](../../site/case.json)

## Limits and next experiments

The generator encodes the anomaly mechanisms and reuses synthetic accounts across periods. This favors detectors designed for the same signals. Results can change with label prevalence, account mix and legitimate bursts. Robust statistics and a fixed threshold are explainable starting points. An Isolation Forest comparison, more generator seeds and unfamiliar account profiles are useful follow-up experiments before discussing broader performance.
