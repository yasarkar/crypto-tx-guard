# Crypto Tx Guard API

A pre-transaction risk scoring service developed for the ESOF401 – Software Deployment and Maintenance final project.

Crypto Tx Guard API is a **transaction firewall** that operates before a wallet or dApp submits a transaction to the network. It passes transaction data through a 4-layer rule engine. In return, it provides an `ALLOW`, `REVIEW`, or `BLOCK` decision, a trust score from 0 to 100, and human-readable reasons.

The service runs **self-contained (offline-first, in-memory)** without an external RPC node, a paid API key, or a database. As a result, it starts the same way on any machine.

Architecture and planning report: [docs/ESOF401_Architecture_Report_Crypto_Tx_Guard_API.md](docs/ESOF401_Architecture_Report_Crypto_Tx_Guard_API.md)

## Architecture

![Crypto Tx Guard API architecture diagram](docs/architecture-diagram.png)

The diagram shows the GitHub Actions and GHCR pipeline, the five services in Docker Compose (app, prometheus, grafana, loki, alloy), and the code, metric, and log paths. Vector source: [`docs/architecture-diagram.svg`](docs/architecture-diagram.svg); PNG copy for the Word report: [`docs/architecture-diagram.png`](docs/architecture-diagram.png).

## Technology stack

- Java 21, Spring Boot 3.5.4 (Web, Validation, Actuator)
- Micrometer and the Prometheus endpoint (`/metrics`; returns the Prometheus exposition format directly)
- Prometheus, Grafana, Loki, and Grafana Alloy (monitoring and log collection; provisioned dashboards, alerts, and data sources)
- Maven, JUnit 5, MockMvc
- Structured JSON logging in ECS format
- Docker (multi-stage image) and Docker Compose
- GitHub Actions (CI/CD) and GHCR

## API endpoints

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/tx/evaluate` | Evaluates a transaction; returns the decision, trust score, and reasons. |
| `GET` | `/api/watchlist` | Lists the in-memory blacklist (`address`, `label`). |
| `POST` | `/api/watchlist` | Adds an address to the blacklist at runtime. |
| `GET` | `/health` | Returns the service status, active rule count, and student ID. |
| `GET` | `/metrics` | Returns the Prometheus metrics directly (`200 OK`, Prometheus text exposition format). |

Only the `health` and `prometheus` Actuator endpoints are exposed: `/actuator/health`, `/actuator/prometheus`. The `/metrics` path is an application route that returns the same Micrometer Prometheus registry content directly with `200 OK`; Prometheus scrapes `/metrics`.

### Example request

`POST /api/tx/evaluate`:

```json
{
  "fromAddress": "0x71C7656EC7ab88b098defB751B7401B5f6d8976F",
  "toAddress": "0xdead00000000000000000000000000000000beef",
  "chain": "ethereum",
  "token": "USDC",
  "amountUsd": 25000,
  "calldata": "0x095ea7b3000000000000000000000000deadbeef00000000000000000000000000000000ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
}
```

### Example response

```json
{
  "evaluationId": "txg-a7bf76e3",
  "decision": "BLOCK",
  "trustScore": 0,
  "detectedIntent": "UNLIMITED_ERC20_APPROVE",
  "addressLabel": "Known Wallet Drainer (Local Threat Intel)",
  "triggeredRules": [
    "BLACKLISTED_DESTINATION",
    "UNLIMITED_ERC20_APPROVAL",
    "HIGH_VALUE"
  ],
  "recommendation": "Transaction blocked: the destination address is on the known phishing/drainer blacklist.",
  "evaluatedAt": "2026-12-22T10:24:24Z"
}
```

`GET /health` response:

```json
{
  "status": "UP",
  "service": "crypto-tx-guard",
  "activeRuleCount": 6,
  "studentId": "20222022429",
  "timestamp": "2026-12-22T10:24:24Z"
}
```

## Rule engine and scoring

Scoring starts at 100. Each triggered finding subtracts its weight from the score. The result is clamped to the 0–100 range. A blacklist match is a **veto**; it sets the score to 0 regardless of other findings.

| Rule class | Signal code | Score impact |
|---|---|---|
| `BlacklistRule` | `BLACKLISTED_DESTINATION` | Veto → 0 |
| `CalldataIntentRule` | `NFT_FULL_APPROVAL` | −50 |
| `CalldataIntentRule` | `UNLIMITED_ERC20_APPROVAL` | −40 |
| `HighValueRule` | `HIGH_VALUE_CRITICAL` | −35 (above 50,000 USD) |
| `HighValueRule` | `HIGH_VALUE` | −20 (above 10,000 USD, not exceeding 50,000 USD) |
| `VelocityRule` | `VELOCITY_ANOMALY` | −35 (5 or more attempts in the last 60 seconds) |
| `SelfOrZeroTransferRule` | `SELF_OR_ZERO_TRANSFER` | −25 |
| `VerifiedProtocolRule` | `VERIFIED_PROTOCOL` | +15 (cap 100) |

Decision bands:

- **70–100 → `ALLOW`** (INFO log)
- **40–69 → `REVIEW`** (WARN log)
- **0–39 → `BLOCK`** (ERROR log)

Notes:

- `HIGH_VALUE_CRITICAL` and `HIGH_VALUE` do not trigger together.
- For `UNLIMITED_ERC20_APPROVAL`, the amount in the `approve` call must be `MAX_UINT256`.
- `NFT_FULL_APPROVAL` is emitted only when `approved = true` in a `setApprovalForAll` call; revoking approval is not penalized.
- The velocity window is 60 seconds. The evaluated request counts toward the window; the 5th attempt and later attempts emit `VELOCITY_ANOMALY`. Expired timestamps are purged on every request.
- The `VERIFIED_PROTOCOL` bonus only affects the score when another finding has lowered it (for example, `HIGH_VALUE` + `VERIFIED_PROTOCOL` = 95). If the destination is on the blacklist, no bonus is emitted.
- `triggeredRules` contains only the signal codes above. The order is alphabetical by rule class name.
- `detectedIntent` values: `NATIVE_TRANSFER`, `ERC20_TRANSFER`, `ERC20_APPROVE`, `UNLIMITED_ERC20_APPROVE`, `NFT_SET_APPROVAL_FOR_ALL`, `UNKNOWN_CONTRACT_CALL`, `UNKNOWN`.
- `addressLabel` is the blacklist label when the destination is on the blacklist, or the verified protocol label when it is a verified protocol. If neither applies, the field is omitted from the response.

## Input validation

- **Addresses:** Leading and trailing whitespace is removed, the value is converted to lowercase with `Locale.ROOT`, and it is checked against the pattern `^0x[a-f0-9]{40}$`. EIP-55 mixed-case notation is accepted. All comparisons use the lowercase form.
- **`chain`:** Must be one of `ethereum`, `arbitrum`, `base`, or `polygon`. Whitespace is removed and the value is converted to lowercase.
- **`amountUsd`:** Required; must be 0 or greater.
- **`token`, `calldata`:** Optional. Missing or blank `calldata` is treated as a native transfer (`detectedIntent` becomes `NATIVE_TRANSFER`); malformed or truncated `calldata` (fewer than two 32-byte ABI words for known selectors) produces no signal and `detectedIntent` becomes `UNKNOWN`.
- **Invalid request:** Rejected with `400 Bad Request` and a WARN log. The same error body fields (`timestamp`, `status`, `error`, `message`, `path`) are returned for 404 Not Found, 405 Method Not Allowed and 415 Unsupported Media Type responses. Unexpected errors return `500 Internal Server Error` with a generic message and an ERROR log.
- **Watchlist (`POST /api/watchlist`):** `address` is required and is validated with the same address rules. `label` is optional; when omitted, `Manual Watchlist Entry (Runtime)` is used. The same address is not added twice; the existing entry and label are preserved, and the request succeeds with `200`.

## Running the service

Requirements: Java 21 (tested with Temurin 21) and Maven 3.x (tested with 3.10.1).

```bash
git clone https://github.com/yasarkar/crypto-tx-guard.git
cd crypto-tx-guard

# Development mode
mvn spring-boot:run

# Or package and run
mvn -DskipTests package
java -jar target/crypto-tx-guard-1.0.0.jar
```

The application listens on `http://localhost:8080`. Quick check:

```bash
curl http://localhost:8080/health
curl -s http://localhost:8080/metrics | head   # 200 OK, Prometheus text format
```

### Running with Docker

The image is built in two stages. The first stage produces the JAR file with the `maven:3.9-eclipse-temurin-21-alpine` image. The second stage runs on `eclipse-temurin:21-jre-alpine` as the non-root user `app`. The `app` service listens on port 8080 and uses the `/health` endpoint for its health check.

```bash
# Build the image and start all services (app, prometheus, grafana, loki, alloy)
docker compose up -d --build

# Status and health check
docker compose ps
curl http://localhost:8080/health

# Logs
docker compose logs -f app

# Stop
docker compose down
```

Image only, without Compose:

```bash
docker build -t crypto-tx-guard:local .
docker run --rm -p 8080:8080 -e STUDENT_ID=20222022429 crypto-tx-guard:local
```

### Example requests

```bash
# Blacklisted destination + unlimited approval + 25,000 USD -> BLOCK, 0
curl -s -X POST http://localhost:8080/api/tx/evaluate \
  -H "Content-Type: application/json" \
  -d '{"fromAddress":"0x71C7656EC7ab88b098defB751B7401B5f6d8976F","toAddress":"0xdead00000000000000000000000000000000beef","chain":"ethereum","token":"USDC","amountUsd":25000,"calldata":"0x095ea7b3000000000000000000000000deadbeef00000000000000000000000000000000ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"}'

# Clean transaction -> ALLOW, 100
curl -s -X POST http://localhost:8080/api/tx/evaluate \
  -H "Content-Type: application/json" \
  -d '{"fromAddress":"0x2222222222222222222222222222222222222222","toAddress":"0x3333333333333333333333333333333333333333","chain":"ethereum","token":"USDC","amountUsd":100}'

# List and add watchlist entries
curl -s http://localhost:8080/api/watchlist
curl -s -X POST http://localhost:8080/api/watchlist \
  -H "Content-Type: application/json" \
  -d '{"address":"0x1111111111111111111111111111111111111111","label":"Test Drainer"}'
```

## Monitoring and logging (Prometheus, Grafana, Loki, Alloy)

`docker compose up -d` starts five services on the same network, publishing host ports on `127.0.0.1` only:

| Service | Address | Description |
|---|---|---|
| `app` | `http://localhost:8080` | Risk scoring service |
| `prometheus` | `http://localhost:9090` | Scrapes `app:8080/metrics` every 5 seconds |
| `grafana` | `http://localhost:3001` | Local administrator account: `admin` / `admin` |
| `loki` | `http://localhost:3100` | Log store; configured as the `Loki` data source in Grafana |

The `alloy` service reads the `app` container logs and sends them to Loki. It does not expose an interface; read its status and error logs with `docker compose logs alloy`.

The Grafana dashboard at `http://localhost:3001/d/crypto-tx-guard` is titled `Crypto Tx Guard API – Yaşar KAR – 20222022429`. The dashboard, alert rules, and data sources are loaded automatically from `monitoring/grafana/provisioning/`; do not edit them through the UI.

Dashboard panels:

1. **Transaction decisions per second:** per-second rate of `ALLOW`, `REVIEW`, and `BLOCK` decisions (`txguard_evaluations_total`).
2. **HTTP 5xx error ratio:** ratio of 5xx responses to all HTTP responses; shows 0 when there are no 5xx responses.
3. **HTTP request rate by status:** HTTP request rate grouped by status code.
4. **Request latency p95:** 95th percentile of HTTP request duration (`http_server_requests_seconds_bucket`).
5. **Watchlist size:** number of addresses in the in-memory blacklist (`txguard_watchlist_size`).
6. **Log volume by level:** log lines per minute (1m window) in Loki, grouped by ECS log level.
7. **Logs by level:** ECS JSON logs from the `app` container; the **Log level** list at the top selects `All`, `INFO`, `WARN`, or `ERROR`.

The alert rule (`HTTP 5xx error ratio above 5%`) is evaluated by the Grafana alert engine every 30 seconds. If the 5xx ratio stays above 5% for 2 minutes, the rule enters the `Firing` state. When there is no traffic, the rule remains quiet (`OK`).

Log flow:

1. `app` writes ECS JSON logs to standard output.
2. Grafana Alloy reads logs from the Docker socket for containers labeled `txguard.logs: "true"` only.
3. Alloy maps the JSON fields `log.level` and `service.name` to Loki labels (`level`, `service`). It also attaches a fixed `student` label to every log stream (`Yaşar KAR - 20222022429`).
4. Loki stores logs in the `loki-data` volume. The Grafana log panel queries `{service="crypto-tx-guard", level=~"$level"}`. The Prometheus `crypto-tx-guard` target carries the same `student` label.

Verification commands:

```bash
# Prometheus targets: crypto-tx-guard -> up
curl -s http://localhost:9090/api/v1/targets

# Provisioned dashboard and alert rule in Grafana
curl -s -u admin:admin "http://localhost:3001/api/search?type=dash-db"
curl -s -u admin:admin http://localhost:3001/api/v1/provisioning/alert-rules

# Log levels and ERROR logs in Loki
curl -s http://localhost:3100/loki/api/v1/label/level/values
curl -s -G http://localhost:3100/loki/api/v1/query_range \
  --data-urlencode 'query={service="crypto-tx-guard", level="ERROR"}' --data-urlencode 'limit=5'
```

The student name and ID in the dashboard title are stored in the `title` field of `crypto-tx-guard.json`. To change them, edit that field and run `docker compose restart grafana`.

## Traffic generation (`scripts/traffic.sh`)

`scripts/traffic.sh` generates traffic for all three decision bands. Each request uses a new sender address, so `VELOCITY_ANOMALY` does not trigger. The script requires only `bash` and `curl`; it works the same way for the Docker Compose stack and for a local application (`mvn spring-boot:run` or `java -jar`). Run it as `bash scripts/traffic.sh` (on Unix-like systems it can also be executed directly because the executable bit is set).

| Request | Input | Expected decision | Score | Log level |
|---|---|---|---|---|
| `normal` | Clean 100 USD transfer | `ALLOW` (HTTP `200`) | 100 | INFO |
| `suspicious` | Unlimited ERC20 approval (`UNLIMITED_ERC20_APPROVAL`) | `REVIEW` (HTTP `200`) | 60 | WARN |
| `blocked` | Blacklisted destination + unlimited approval + 25,000 USD | `BLOCK` (HTTP `200`) | 0 | ERROR |
| `invalid` | Malformed `fromAddress` (`0x1234`) when `INCLUDE_ERRORS=1` | HTTP `400 Bad Request` | — | WARN |
| `not_found` | `GET /api/does-not-exist` when `INCLUDE_ERRORS=1` | HTTP `404 Not Found` | — | WARN |

```bash
# With the Docker Compose stack running: one round every 2 seconds until Ctrl+C
bash scripts/traffic.sh

# Locally (mvn spring-boot:run or java -jar): 5 rounds, 1 second apart
ROUNDS=5 INTERVAL=1 bash scripts/traffic.sh

# Different address or port
BASE_URL=http://localhost:8080 ROUNDS=3 bash scripts/traffic.sh
```

| Variable | Default | Description |
|---|---|---|
| `BASE_URL` | `http://localhost:8080` | API address |
| `ROUNDS` | `0` | Number of rounds; `0` runs until Ctrl+C |
| `INTERVAL` | `2` | Wait between rounds (seconds) |
| `INCLUDE_ERRORS` | `1` | Send HTTP `400`/`404` client-error requests each round (`1` or `0`) |

Each round sends 3 transaction requests (plus 2 HTTP `4xx` requests when `INCLUDE_ERRORS=1`) and compares each decision or HTTP status with the expected value. If any response is unexpected, the script exits with code 1. The application has no fault-injection endpoint and does not intentionally generate HTTP `5xx` responses; `BLOCK` evaluations emit `ERROR`-level logs for Loki.

## Configuration

Main settings in `src/main/resources/application.yml`:

| Key | Default | Description |
|---|---|---|
| `server.port` | `8080` | HTTP port |
| `management.endpoints.web.exposure.include` | `health,prometheus` | Exposed Actuator endpoints |
| `management.prometheus.metrics.export.enabled` | `true` | Creates the `PrometheusMeterRegistry` that serves `GET /metrics` |
| `management.metrics.distribution.percentiles-histogram.http.server.requests` | `true` | HTTP latency histogram; required for the p95 panel |
| `logging.structured.format.console` | `ecs` | ECS JSON format for console logs |
| `txguard.threat-intel.path` | `classpath:threat-intel.json` | Threat intelligence file |
| `txguard.velocity.window-seconds` | `60` | Velocity rule window (seconds) |
| `txguard.velocity.max-attempts` | `5` | Attempt count required for `VELOCITY_ANOMALY` |
| `txguard.student-id` | `${STUDENT_ID:20222022429}` | `studentId` in the `GET /health` response |

The template for environment variables is in `.env.example`. For local runs, pass values on the command line:

```bash
STUDENT_ID=20222022429 mvn spring-boot:run
```

`docker compose` reads the `.env` file in the project root automatically:

| Variable | Default | Description |
|---|---|---|
| `STUDENT_ID` | `20222022429` | `studentId` in the `GET /health` response; passed to the Compose `app` service |
| `APP_PORT` | `8080` | Host port of the `app` service in Compose |
| `PROMETHEUS_PORT` | `9090` | Host port of the `prometheus` service in Compose |
| `GRAFANA_PORT` | `3001` | Host port of the `grafana` service in Compose (container port 3000) |
| `GRAFANA_ADMIN_USER` | `admin` | Grafana local administrator user |
| `GRAFANA_ADMIN_PASSWORD` | `admin` | Grafana local administrator password; for local use only |
| `LOKI_PORT` | `3100` | Host port of the `loki` service in Compose |

The real `.env` file is excluded by `.gitignore` and is not committed to the repository.

## Tests

```bash
mvn test
```

The tests require no external services; `threat-intel.json` is read from the classpath. Coverage:

- Unit tests for the 6 rule classes
- Address normalization and decision bands
- `TxEvaluationService`: scoring, veto, single and combined findings, validation layer
- MockMvc tests for the 4 endpoints (`/health`, `POST /api/tx/evaluate`, `GET` and `POST /api/watchlist`), the `/metrics` endpoint, and 404/405/415 error responses

## CI/CD pipeline

`.github/workflows/ci.yml` runs on pushes to `main`, pull requests to `main`, and manual triggers (`workflow_dispatch`).

The steps run in sequence within a single job:

1. **Build:** Installs JDK 21 (Temurin), caches Maven dependencies, and runs `mvn -B compile`.
2. **Test:** Runs all unit and MockMvc tests with `mvn -B test`.
3. **Package:** Builds the Docker image with the tags `ghcr.io/<owner>/<repo>:<commit-sha>` and `:latest`. The JAR is produced in the build stage of the Dockerfile.
4. **GHCR push:** Runs on the `main` branch only. Logs in to `ghcr.io` with `GITHUB_TOKEN` (`packages: write` permission) and pushes both tags. On pull requests, the image is built but not pushed.

No secrets are stored in the repository. The image name follows `ghcr.io/<owner>/<repo>` and is converted to lowercase.

## Threat intelligence

`src/main/resources/threat-intel.json` contains two lists: `blacklist` and `verifiedProtocols`. The application loads the file at startup, converts addresses to lowercase, and validates them. If any address is invalid, the application does not start.

The entries in the file are local and synthetic (for example, `Known Wallet Drainer (Local Threat Intel)`). They are not a real-time threat feed.

## Project structure

```text
.
├── .github/workflows/ci.yml           # Build → Test → Package (Docker image) → GHCR push
├── docs/
│   ├── ESOF401_Architecture_Report_Crypto_Tx_Guard_API.md  # Architecture and planning report
│   ├── architecture-diagram.svg       # Architecture diagram (vector source)
│   ├── architecture-diagram.png       # Architecture diagram (PNG for the Word report)
│   └── evidence/                      # Evidence screenshots
├── monitoring/
│   ├── prometheus/prometheus.yml             # app:8080/metrics scrape settings
│   ├── loki/loki-config.yml                  # Loki storage and schema settings
│   ├── alloy/config.alloy                    # Agent that sends app logs to Loki
│   └── grafana/provisioning/
│       ├── datasources/prometheus.yml        # Prometheus data source
│       ├── datasources/loki.yml              # Loki data source
│       ├── dashboards/dashboards.yml         # Dashboard provider
│       ├── dashboards/crypto-tx-guard.json   # Dashboard with 7 panels
│       └── alerting/rules.yml                # 5xx error ratio alert rule
├── scripts/traffic.sh                 # Normal (ALLOW), suspicious (REVIEW), and blocked (BLOCK) traffic
├── src/main/java/com/esof401/txguard/
│   ├── TxGuardApplication.java
│   ├── controller/                    # 4 endpoints, /metrics endpoint and error handling
│   ├── model/                         # DTOs, Decision, RuleFinding, AddressNormalizer, CalldataParser
│   ├── rules/                         # RiskRule interface and 6 rule classes
│   └── service/                       # TxEvaluationService, ThreatIntelStore, VelocityTracker
├── src/main/resources/
│   ├── application.yml
│   └── threat-intel.json
├── src/test/java/com/esof401/txguard/  # Unit and MockMvc tests
├── .env.example                       # Environment variable template (no real secrets)
├── .gitignore
├── Dockerfile                         # Multi-stage: Maven + JDK 21 build, Temurin 21 JRE Alpine runtime
├── .dockerignore
├── docker-compose.yml                 # app, prometheus, grafana, loki, and alloy services
├── Yasar_KAR_20222022429_ESOF401_Final.docx  # Final Word report
├── pom.xml
└── README.md
```

## Known limitations

- **The watchlist is not persistent:** Entries are kept in memory. When the application restarts, addresses added at runtime are lost; only the contents of `threat-intel.json` remain.
- **The watchlist has no authentication:** The `POST /api/watchlist` endpoint is open for demo convenience. The service should be used only from `localhost` or the internal Docker network. Authentication must be added for any environment exposed to the internet.
- **No delete or update endpoints:** Only list and add endpoints are provided.
- **No on-chain data is read:** Address, balance, and contract verification are not performed through an external RPC. All analysis runs on local files and rules.
- **The threat list is local:** The blacklist and verified protocol list do not come from a real-time source.
- **Log retention:** Loki runs as a single node and stores logs in the `loki-data` Docker volume. `docker compose down -v` removes the volumes and the logs.

## Security

- The repository contains no passwords, API keys, or access tokens. `.env` files are excluded by `.gitignore`. `.env.example` contains sample values only.
- The CI pipeline uses the repository's own `GITHUB_TOKEN` for GHCR login and push. No password or token is stored in the repository.
- Grafana's local administrator account defaults to `admin` / `admin`. This account is for local demonstration only. To use different credentials, set `GRAFANA_ADMIN_PASSWORD` in the `.env` file.
- If you find a security vulnerability or misconfiguration, please open an issue.

## Evidence screenshots

The `docs/evidence/` folder contains the screenshots collected for submission:

| File | Content |
|---|---|
| `01-grafana-dashboard.png` | Grafana dashboard; student name and ID in the title, 7 panels with live data |
| `02-prometheus-targets.png` | Prometheus Targets; `crypto-tx-guard` target `UP` |
| `03-loki-log-search.png` | Loki log search in Grafana Explore (`ERROR` and `WARN` logs) |
| `04-github-actions.png` | GitHub Actions CI run (Build → Test → Package → GHCR push) |

## Roadmap

- **Week 1 (completed):** Spring Boot project, 4 endpoints, 6 rule classes, address normalization, structured JSON logging, unit and MockMvc tests, `.gitignore`, `.env.example`, and `README.md`.
- **Week 2 (completed):** Multi-stage `Dockerfile`, `.dockerignore`, `docker-compose.yml` (`app` service), and the GitHub Actions `ci.yml` workflow (Build → Test → Package → GHCR push).
- **Week 3 (completed):** Prometheus + Grafana (scrape, 7-panel dashboard, 5xx error ratio alert rule), Grafana Alloy + Loki logging (bonus; log panel by level in the dashboard), and `scripts/traffic.sh` (normal, suspicious, and blocked traffic).
- **Week 4 (completed):** The architecture diagram was added as `docs/architecture-diagram.svg` with a PNG copy at `docs/architecture-diagram.png`; evidence screenshots were collected in `docs/evidence/`. A clean-clone reproducibility test was performed. The final Word report was added as `Yasar_KAR_20222022429_ESOF401_Final.docx` (configuration explanations, evidence, issues, and lessons learned).
