# UPI-Style Payment & Ledger Engine (SIMULATED)

[![verify](https://github.com/omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine/actions/workflows/verify.yml/badge.svg)](https://github.com/omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine/actions/workflows/verify.yml)

Educational backend project that simulates UPI-like payment flows and a double-entry ledger.

> **Important:** This project is **SIMULATED**. It has **no real NPCI/UPI/bank integration**, no real money movement, and makes **no compliance or production-readiness claims**.

## What it includes
- Java 25 / Spring Boot 4.1.x / Maven / PostgreSQL / Flyway
- Auth (Argon2id, JWT access tokens, refresh-token rotation/reuse detection)
- Accounts + VPAs (ownership checks, masked VPA resolution)
- Double-entry ledger (BIGINT paise, immutable balanced journals, DB triggers, reconciliation)
- Transfers/funding/refunds/payment requests with idempotency
- Simulated external transfer timeout -> PENDING -> recovery
- Outbox + conditional Kafka publisher/consumer (idempotent processed_events, DLQ)
- Fraud rules (SIMULATED), notifications (SIMULATED), audit logs, integrity/settlement jobs
- Admin endpoints + minimal admin dashboard (`/admin-dashboard.html`)
- Prometheus metrics endpoint + local Grafana compose

## Run locally (full stack)
```bash
cp .env.example .env   # edit values for local use; never commit .env
docker compose -f docker-compose.full.yml up --build
```
App: http://localhost:8080  
Health: http://localhost:8080/actuator/health

For local load/benchmark runs only (rate limiting disabled intentionally for measurement, not for demo/normal use):
```bash
docker compose --env-file .env.bench -f docker-compose.full.yml up -d --build
```

## Run tests
```bash
./mvnw verify
```
Uses Testcontainers (Docker required).

## Demo
With the app running:
```bash
./scripts/demo.sh
```
Covers: success, duplicate idempotency, failed transfer, concurrent transfers, refund. Reconciliation endpoint requires an ADMIN token.

## Docs
- `docs/status.md` - factual status (IMPLEMENTED/TESTED/SIMULATED/PLANNED)
- `docs/implementation-plan.md` - phase plan
- `docs/adr/` - architecture decisions
- `docs/threat-model.md` - threat model
- `docs/diagrams.md` - Mermaid diagrams
- `docs/backup-restore-drill.md` - backup/restore evidence
- `docs/perf/report.md` - k6 load test evidence
- `docs/questions-for-human.md` - conservative assumptions

## Security / secrets
- `JWT_SECRET` is required (>=32 bytes) and must be supplied via env/secret manager.
- Boot's generated default security user is disabled (tested); the app has no `UserDetailsService` bean.
- Springdoc API docs and Swagger UI are disabled by default; enable only with the `dev` profile (tested).
- All integration tests use the restricted `ledger_app` role. Posted journal rows are append-only: UPDATE/DELETE is denied, and unbalanced journals fail at commit (tested).
- Chaos test covers Postgres stop/restart during an in-flight payment (Docker stop/start, same data volume, stable JDBC URL): reconciliation stays balanced and the same Idempotency-Key retries without double spend (tested, SIMULATED).
- No secrets committed. `.env` is ignored.
- Rate limiting is per-instance in-memory (SIMULATED/local).

## What is and is not implemented
| Area | Status | Notes |
|---|---|---|
| Double-entry ledger, BIGINT paise, immutable/balanced journals | Implemented/Tested | DB triggers + service checks |
| Idempotency, locking, refunds, reconciliation | Implemented/Tested | Concurrency/property tests |
| Auth (Argon2id, JWT, refresh rotation/reuse detection) | Implemented/Tested | |
| Simulated external timeout -> PENDING recovery | Implemented/Tested | No real PSP/bank |
| Kafka outbox publish/consume/DLQ/idempotent consumer | Implemented/Tested (real Testcontainers Kafka + fast mock tests) / SIMULATED | Real broker test covers publish/consume, duplicate/idempotency, DLQ, broker restart + outbox retry; no real external Kafka ops |
| Fraud/notifications/audit/settlement | Implemented/Tested (SIMULATED) | Rule-based |
| Admin dashboard/Grafana | Implemented (local) | Minimal |
| Chaos (DB restart during in-flight payment) | Tested (SIMULATED) | Docker stop/start preserves data; no kill-during-load restart test |
| k6 5-minute scenarios (transfer, overspend, duplicate idempotency, hot contention, mixed read/write) | Run/Recorded (SIMULATED, local single-machine) | Raw: `docs/perf/k6-5min-raw.txt`, `docs/perf/k6-5min-after-raw.txt`, `docs/perf/k6-mixed-only.txt`, `docs/perf/k6-hot-only.txt`. Before combined run had k6 JWT-expiry script bug (fixed: per-VU login). After fix (combined): success 99.99%, overspend 100%, duplicate 100%; hot/mixed degraded under 26-min sequential local saturation. Isolated fresh-stack 5m runs: mixed 99.99% (223027/223048), hot 99.99% (135496/135508); post-hot recovery check passed (health/balance/transfer). Rate limiting disabled only in `.env.bench`. Not production-representative. |
| Blocking HIGH/CRITICAL dep+image scan gate | Implemented/Tested in CI | Pinned Trivy/actions, Docker image build+scan, .trivyignore with justification+expiry |
| Fresh-clone demo script (success/fail/concurrent/duplicate/refund/reconciliation) | Tested (local) | Real output in `docs/demo-output.md` |
| Real NPCI/UPI/bank/PSP integration | Not implemented | Simulated only |
| Compliance / production readiness | Not claimed | Educational project |

## CI
- `verify` workflow runs `./mvnw -B -ntp verify` (includes JaCoCo check).
- `security-scan` workflow builds the Docker image and runs pinned Trivy dependency (filesystem) + image scans; workflow fails on HIGH/CRITICAL findings (`--ignore-unfixed=false --exit-code 1`). `.trivyignore` entries require justification + expiry (only upstream temurin `pebble` Go-binary entries currently ignored; expires 2026-06-30). Trivy DB is cached with retry for rate-limit resilience.
- Dependabot configured for Maven and GitHub Actions.

## Repo polish
- `LICENSE` (MIT), `CONTRIBUTING.md`, `SECURITY.md`, issue templates.
- Architecture diagram: `docs/diagrams.md`.

## License
MIT (see `LICENSE`). Educational/simulated use only.
