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
# requires Docker
export JWT_SECRET='local-dev-secret-local-dev-secret-32bytes'
docker compose -f docker-compose.full.yml up --build
```
App: http://localhost:8080  
Health: http://localhost:8080/actuator/health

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
| k6 load suite (5-min scenarios) | Partially run | 20s local run recorded; 5-min suite PLANNED |
| Real NPCI/UPI/bank/PSP integration | Not implemented | Simulated only |
| Compliance / production readiness | Not claimed | Educational project |

## CI
- `verify` workflow runs `./mvnw -B verify` (includes JaCoCo check).
- `security-scan` workflow runs Trivy filesystem scan report (non-blocking; see ADR 009).

## License
Educational use.
