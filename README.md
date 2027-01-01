# Transaction Monitor

A synthetic financial crime investigation lab. Submit a payment, inspect why the detector flagged it, review an evidence-linked AI draft, and record the analyst’s decision. The decision, actor, rationale, and any use of the AI draft appear in the audit trail.

[Try the two-minute public replay](https://faww6z.github.io/transaction-monitor/) · [Explore the transaction network](https://faww6z.github.io/transaction-monitor/network.html) · [Detection benchmark](docs/evaluation/README.md)

![Local analyst overview with interactive transaction and risk charts](docs/screenshots/overview.png)

[Local investigation screenshot](docs/screenshots/local-investigation.png) · [Mobile replay screenshot](docs/screenshots/public-mobile.png)

The public replay uses the same synthetic case and saved report as the live local demo. Public visitor decisions stay in the browser session. The local application runs the detector, calls Ollama, and saves analyst actions to PostgreSQL.

## Run the live local demo

Install Docker and Ollama. On an Apple Silicon Mac, run Ollama natively to use Metal. The demo uses `qwen3:1.7b`, a compact quantized model. [Ollama for macOS](https://docs.ollama.com/macos) · [Model card and licence](https://ollama.com/library/qwen3:1.7b)

1. Start Ollama and pull the model.

   ```sh
   ollama pull qwen3:1.7b
   ```

2. Copy [.env.example](.env.example) to `.env`. Fill in distinct local passwords for the database, analyst, and ingestion roles. The example includes the Docker Desktop host gateway for Ollama.

3. Start the application and fresh demo database.

   ```sh
   docker compose up --build -d
   ```

4. Open [localhost:8080](http://localhost:8080), sign in as `analyst`, and choose **Run demo case**. Inspect the points and transaction history, select **Run live investigation**, and watch the investigation panel refresh automatically. Review the draft and citations, then record a disposition and rationale.

For macOS installations where the container cannot reach local Ollama, run the database in Docker and Java on the host. This keeps Ollama on its localhost address. Use JDK 21 and the same credentials set in `.env`.

```sh
docker compose -f docker-compose.yml -f compose.host.yml up -d db
export SPRING_DATASOURCE_PASSWORD='your-local-db-password'
export APP_SECURITY_PASSWORD='your-local-analyst-password'
export APP_INGEST_PASSWORD='your-local-ingest-password'
export OLLAMA_BASE_URL='http://127.0.0.1:11434'
./mvnw spring-boot:run
```

On Linux, set `OLLAMA_BASE_URL` to the endpoint reachable from the application container or use the host-Java setup. For the optional host database port, set `MONITOR_DB_PORT` and the matching `SPRING_DATASOURCE_URL`.

## Appearance

Use the sun and moon controls on the sign-in screen, analyst pages or replay. Monitor follows the device preference until you make a choice. The preference is stored locally per origin and syncs between tabs. The hosted replay and localhost therefore remember separate choices. If browser storage is blocked, the toggle still works for the current page.

On the overview, select 7, 14 or 30 days. Toggle a series from the legend, hover or tap a date, or tab into the chart and use the left and right arrow keys. Escape hides the tooltip.

The Spring build packages the same `site/theme` assets used by the standalone replay. Keep that directory with the replay when publishing. The bundled Bodoni Moda, Barlow Condensed, IBM Plex Sans, IBM Plex Mono and Lucide assets include their licenses there.

[Light overview](docs/screenshots/overview.png) · [Dark overview](docs/screenshots/overview-dark.png)

## Review workflow

**Load sample data** adds a one-time synthetic month to the local database. The chart can end on either the latest recorded event date or the end of the sample period. Toggle series or change the date range to inspect activity. Use Cmd/Ctrl + K for transaction search.

The dashboard links to a priority queue, account and transaction search, searchable audit events and the validation and holdout results. Analysts can claim or release cases and reopen earlier reports from investigation history. Assignment records ownership in this single-analyst demo. It does not grant access rights. Each terminal decision needs a rationale.

Starting the demo reuses an active case. After closure it creates a new isolated account and retains previous decisions. The ingestion API excludes the internal colon-delimited identifiers. Export checks every seed transaction before returning a fixture. Use a fresh synthetic database. Previous unscoped demo records cannot be exported.

Local startup requires database, analyst and ingestion passwords. Only test resources include fixture credentials. The dashboard reads the packaged benchmark snapshot. Regenerate the results and chart before rebuilding to update it.

## Transaction network

The [public network](https://faww6z.github.io/transaction-monitor/network.html) uses a separate 30-day synthetic snapshot with 7-day and 30-day filters. It shares the local graph renderer and saves the same theme preference as the replay. To regenerate the snapshot, use a fresh disposable database with only **Load sample data** and run `psql -At -f scripts/export-network.sql > site/activity.json` against that database. Never export customer data.

Choose **Load sample data** and open **Network**. Select a counterparty to see which accounts interacted with it, filter to **Alerts only**, or select a related account and choose **Explore this account**. You can also open the current network from a customer profile or alert.

The map covers 7, 30 or 90 days through the focus account’s latest event. The minimum applies to each transaction before ranking. The map shows up to five counterparties by gross volume and four other accounts by shared counterparty count, breaking ties by volume then ID. Each pair contributes its latest 20 events to the displayed counts and totals. Arrows follow the balance rules, with cash in flowing toward the account. A common counterparty does not establish a direct transfer or common ownership. Separate seeded case replays stay isolated.

[Light theme](docs/screenshots/network-light.png) · [Dark theme](docs/screenshots/network-dark.png) · [Mobile layout](docs/screenshots/network-mobile.png)

## Customer profiles

Choose **Load sample data**, then **Customers**. Search for Avery Brooks and switch between the two accounts. Each account shows the last 30 days ending at its latest event, expected versus observed volume, median amount, frequent counterparties and recent cases. Select an alert to inspect the earlier activity known when the transaction arrived.

[Customer workspace](docs/screenshots/profile.png) · [Mobile layout](docs/screenshots/profile-mobile.png)

All customer details and review tiers are fictional. Each seeded investigation has an isolated customer. Arbitrary ingestion IDs remain unlinked. The profile is read-only and does not change scoring, AI prompts or the public replay.

## What the detector and agent do

- **Detection.** Java evaluates existing amount, type, and balance rules plus account-relative payment size and velocity. PostgreSQL records the score, detector version and factor details. The signal uses only transaction history that was already available at scoring time.
- **AI investigation.** Spring AI sends a bounded tool-selection schema to Ollama. The model selects evidence reads, the application binds each call to its alert, and the model chooses observed evidence, guidance citations and a recommendation. The report renders the observed facts directly from the cited evidence. Evidence includes a versioned set of three FINTRAC source notes filtered by rule and account context. This is a curated reference set with no live regulatory updates.
- **Human control.** Analysts can escalate or dismiss with a rationale and optionally accept or reject the draft recommendation. The model cannot make a disposition. Model errors leave all manual review controls available.

[Architecture and database schema](docs/architecture.md) · [API reference](docs/api.md) · [OpenAPI spec](docs/openapi.yaml)

## Test and reproduce

With a fresh local PostgreSQL database and its credentials exported as above, run:

```sh
./mvnw verify
./mvnw -Dtest=SyntheticEvaluationTest -Devaluation.output=docs/evaluation test
python3 scripts/verify_live.py --url http://127.0.0.1:8080
```

The Maven suite checks PostgreSQL migrations, existing rules, event-time eligibility, ingestion retries, audit consistency and evidence validation. The live smoke test verifies role boundaries, the seeded case and Ollama’s output. To export a new **synthetic** replay fixture from a test database, add `--fixture site/case.json`. Add `--decision` to exercise a simulated escalation. Serve `site/` over HTTP to preview the static replay.

## Limits

This is an educational prototype. Scores indicate review priority. The detection experiment uses simulated labels and does not estimate real-world fraud rates, regulatory compliance or operational savings. The local version has a single review workspace and one investigation worker. The public site performs no live scoring or inference. See the [evaluation notes](docs/evaluation/README.md) and [portfolio materials](docs/portfolio.md) for limitations and next steps.
