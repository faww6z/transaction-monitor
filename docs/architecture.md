# Architecture

```mermaid
flowchart LR
    Intake[Machine ingest or seeded demo] --> Write[Spring Boot ingest]
    Write --> Detect[Rules and account behavior]
    Detect --> DB[(PostgreSQL)]
    DB --> Review[Thymeleaf analyst workspace]
    Review -->|Request draft| Worker[Investigation worker]
    Worker -->|Select reads and draft| Ollama[Local Ollama]
    Worker -->|Case-scoped reads| DB
    Guidance[Versioned FINTRAC source notes] --> Worker
    Worker -->|Report and tool events| DB
    Review -->|Human decision| DB
    Review -->|Export verified synthetic case| Replay[GitHub Pages replay]
```

The ingest request saves a transaction, score, evidence and any triggered alert in a single database transaction. Account history uses event occurrence time and recorded availability. An optional external ID makes retries return the original score. An account without enough prior activity retains rule scoring and gets a reason explaining the history limit.

The worker claims persisted runs from the database independently of ingestion. Each round gives the model a restricted JSON schema containing the allowed evidence reads. The application validates the selection and binds each read to the alert. A final schema lets the model choose evidence IDs, guidance IDs, interpretation, uncertainty and a review recommendation. The report copies each factual observation from the underlying evidence. Audit rows record tool names, model or application origin, evidence IDs, timing, actor and disposition. Raw model reasoning is outside the audit record.

The analyst controls case state. Closure retires queued and running requests with a recorded reason. An already issued model request may finish, but the worker only stores a result while its run remains active. The decision update locks the alert row and records the status and audit event together. References to an AI draft must point to a completed investigation for that alert. The browser uses session authentication and CSRF protection. The ingest API uses a separate stateless identity and accepts JSON. The supplied Docker configuration binds the UI to loopback and keeps the database on its private network.

## Database

| Table | Keys and purpose |
| --- | --- |
| `customers` | Synthetic customer identity, occupation, home region and assigned review tier. |
| `accounts` | Optional owner, opening date and expected 30-day volume. Multiple accounts can reference one customer. |
| `transactions` | Identity primary key. Optional account, counterparty and external IDs plus occurrence and availability timestamps. External IDs are unique. Monetary amounts use `NUMERIC(19,2)`. |
| `risk_scores` | One score per transaction. Rules, statistical and hybrid priorities, detector version and timestamp. |
| `risk_factors` | One row per score and factor code. Human-readable observed metrics and the applicable contribution. |
| `alerts` | One alert per qualifying transaction and score. Status, optional assignee and current analyst note. |
| `alert_events` | Append-only status changes with actor, note and time. An optional completed investigation reference records a draft disposition. |
| `investigation_runs` | Per-alert queued, running, completed or failed draft attempts. A partial unique index prevents duplicate active requests for one alert. |
| `investigation_tool_events` | Ordered tool events per run with evidence IDs, outcome and duration. |

The [Flyway migrations](../src/main/resources/db/migration) are the canonical schema. The demo uses a fresh synthetic volume. An upgrade of an older deployment needs its own schema reconciliation and validation.

## Customer intelligence

V8 backfills distinct account IDs and links only reserved synthetic fixtures. The optional transaction account key references accounts. Ingestion registers unknown accounts atomically without assigning an owner. Demo accounts are scoped per replay. The sample directory hides accounts without transactions.

CustomerProfiles reads the current summary in a repeatable-read transaction. All aggregates are account-specific and compare nominal amounts in the same assumed currency. The window is the 720 hours ending at that account's latest event, excluding the lower boundary. Incomplete histories are not extrapolated. Review tiers and expected values are preset illustration data, independent of the observed transactions.

The alert panel instead uses the prior 720 hours with the lower boundary included, requiring an earlier insertion ID, a creation timestamp no later than the subject and an event time at or before it. It counts all eligible rows. The detector separately limits its history to 200. Opening the current profile can reveal later information. Neither view feeds the detector or model.
