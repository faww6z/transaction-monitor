# Portfolio walkthrough

## Executive business case

Analysts often need to collect transaction histories, interpret why a rule fired, and write up the evidence before they can disposition an alert. This prototype connects those tasks in one workspace. It shows how a historical signal can surface an unusual payment that passed isolated balance checks. The analyst can inspect the contributing observations, use a draft as supporting evidence, and record a decision with attribution.

Its design keeps the decision boundary in the application. The detector and its record are deterministic, Ollama has read-only case tools, and the human controls the outcome. The synthetic benchmark compares alternatives at a fixed queue size. The hypothesis to test in future work is that better alert descriptions and evidence assembly reduce manual triage time. This project measures synthetic detection and local workflow behavior. It makes no savings or production performance claim.

The public replay is static and designed for $0 incremental hosting. Docker and native Ollama are the local path. The portfolio covers applied statistics, Java application design, relational data, and bounded tool orchestration in one case.

## 75-second product demo

| Time | Show | Say |
| --- | --- | --- |
| 0–10 s | Open the public replay on the synthetic payment. | A rules-only alert tells an analyst what fired. This workspace also shows the account history behind the score. |
| 10–24 s | Inspect the account chart and risk factors. | This payment is unusual for the account even though its balances reconcile. |
| 24–44 s | Cut to a recorded local investigation run and open its report. | The local model requests case evidence and selects the observations and citations for the report. |
| 44–62 s | Open evidence and FINTRAC source notes, then record a rationale. | The analyst checks the observations, considers the uncertainty and owns the decision. |
| 62–75 s | Show the audit event and link to the benchmark. | The case history records the decision. The benchmark compares methods at the same alert volume. |

Show the live local run label and the saved public replay label on screen. Keep identifying information synthetic.

## Five-minute technical walkthrough

| Time | Topic |
| --- | --- |
| 0:00–0:35 | Show the Spring Boot, PostgreSQL, Thymeleaf and local Ollama architecture. State the synthetic scope. |
| 0:35–1:35 | Follow ingestion, external ID retry, transaction timestamps and the atomic score/evidence/alert write. |
| 1:35–2:25 | Explain robust amount deviation, velocity, review budgets, and the synthetic holdout results and limitations. |
| 2:25–3:35 | Run the local investigator. Show the model-selected tools, bounded inputs, evidence IDs, source dates and structured draft validation. |
| 3:35–4:25 | Record a decision and open the audit row. Explain how manual review remains available if the model fails. |
| 4:25–5:00 | Show the public replay, reproducibility commands and the next experiments. |
