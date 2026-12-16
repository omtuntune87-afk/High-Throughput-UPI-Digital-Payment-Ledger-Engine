# Implementation Status

This file tracks implementation status factually.  
Allowed states: **PLANNED**, **IMPLEMENTED**, **TESTED**, **SIMULATED**.

**Last updated:** 2026-12-16 (Phase 2 foundation complete; starting Phase 3)

## Summary

- Repository assessed: empty clone, empty old project folder.
- Phase 1 documentation created.
- Phase 2 foundation code/tests/docs implemented locally.
- `./mvnw verify` passed locally (unit + ArchUnit + Testcontainers IT). Local app smoke passed against Docker Compose Postgres.
- No payment/ledger/auth business features implemented.

## Phase status

| Phase | Status | Notes |
|---|---|---|
| Phase 1 - Analysis / ADRs | IMPLEMENTED (docs only) | Assessment, status tracker, and ADRs 001-004 created. No code. |
| Phase 2 - Foundation | TESTED | Maven wrapper + Spring Boot 4.1.3 scaffold, Docker Compose Postgres (healthcheck), Flyway V1 baseline with migrator/app DB role separation, safe `ApiError` handler + correlation IDs, ECS JSON logging, Actuator health/liveness/readiness, ArchUnit + unit tests + Testcontainers startup/migration IT. Local `./mvnw verify` passed; local smoke passed; GitHub Actions verify run 49854076607 green. |
| Phase 3 - Users and accounts | PLANNED | Auth, roles, accounts, VPA, API versioning, OpenAPI. |
| Phase 4/5 - Payment and ledger | PLANNED | Build together: ledger first, then transfer/idempotency/locking/refunds/reversals. |
| Phase 6 - Advanced | PLANNED | Pending recovery, outbox, Kafka, fraud, settlement, integrity job, admin/metrics. |
| Phase 7 - Testing and performance | PLANNED | Failure/chaos tests, k6, partitioning study; measured report only. |
| Phase 8 - Polish | PLANNED | Backup/restore drill, scans, docs, diagrams, README, demo script. |

## Feature tracker

| Feature | Status | Evidence / notes |
|---|---|---|
| Repo assessment (`docs/assessment.md`) | IMPLEMENTED | Documents empty repo/old folder and default stack. |
| Implementation status tracker (`docs/status.md`) | IMPLEMENTED | This file. |
| ADR 001 - Stack and modular monolith | IMPLEMENTED | Default stack selected because repo is empty. |
| ADR 002 - Ledger model and money invariants | IMPLEMENTED | BIGINT paise, immutable balanced journals, DB-enforced invariants. |
| ADR 003 - Payment atomicity, idempotency, concurrency | IMPLEMENTED | Single DB tx, idempotency record, pessimistic locking. |
| ADR 004 - Async/outbox, simulated network, fraud defaults | IMPLEMENTED | Outbox + PENDING on timeout; default fraud/currency/refund decisions recorded. |
| ADR 005 - Phase 2 foundation boundaries and DB roles | IMPLEMENTED | Records package-boundary/role/error/logging decisions for foundation. |
| Maven wrapper + Spring Boot project skeleton | TESTED (local) | `pom.xml`, wrapper files, Spring Boot 4.1.3 app; `./mvnw verify` passed locally on 2026-12-16. |
| Docker Compose (PostgreSQL) | IMPLEMENTED (local smoke) | `docker-compose.yml` + init script; local `docker compose up -d db` became healthy. |
| Flyway baseline migration | TESTED (local) | `V1__foundation_schema.sql` applied by Testcontainers IT and local app startup. |
| Central API error handling | TESTED (local) | `ApiError` + `GlobalExceptionHandler`; unit/slice tests and local 404 smoke returned safe JSON with correlation ID. |
| JSON logging + correlation IDs | TESTED (local) | ECS console logging enabled; `X-Correlation-Id` propagated/echoed; log line contained `correlation_id`. |
| Actuator health/liveness/readiness | TESTED (local) | Exposed health/info only; local curl and Testcontainers IT returned UP. |
| ArchUnit boundary test | TESTED (local) | Package boundary/cycle rules passed in `./mvnw verify`. |
| Testcontainers startup/migration IT | TESTED (local) | `PostgresFlywayStartupIT` passed with real Postgres container and role checks. |
| GitHub Actions verify workflow | TESTED | `.github/workflows/verify.yml` green on push (`gh run` 49854076607, 2026-12-16). |
| Auth/users/roles/refresh tokens | PLANNED | Not started. |
| Accounts/VPA | PLANNED | Not started. |
| Ledger (journals/entries/balances) | PLANNED | Not started. |
| Transfer/payment workflow | PLANNED | Not started. |
| Idempotency enforcement | PLANNED | Not started. |
| Concurrency locking | PLANNED | Not started. |
| Refunds/reversals | PLANNED | Not started. |
| Simulated external network | PLANNED | No real NPCI/UPI/bank integration; simulation only when built. |
| PENDING timeout recovery | PLANNED | Not started. |
| Outbox publisher / Kafka integration | PLANNED | Not started. |
| Fraud rules/scoring | PLANNED | Not started. |
| Reconciliation/settlement/integrity checks | PLANNED | Not started. |
| Admin dashboard/metrics | PLANNED | Not started. |
| Test suite (`./mvnw verify`) | TESTED (local) | Passed 2026-12-16: 11 tests, 0 failures, 0 errors (3 ArchUnit + 4 web/filter + 4 handler + 3 IT). |
| Performance/load report | PLANNED | No benchmarks run; no numbers invented. |

## Verification log

| Date | Command | Result | Notes |
|---|---|---|---|
| 2026-12-14 | N/A | N/A | Phase 1 documentation only; no application build/tests to run. |
| 2026-12-16 | `./mvnw verify` | PASS | Tests run: 11, Failures: 0, Errors: 0, Skipped: 0 (surefire: 3 ArchUnit + 4 GlobalExceptionHandlerTest + 4 CorrelationIdFilterTest; failsafe: 3 PostgresFlywayStartupIT). BUILD SUCCESS. |
| 2026-12-16 | Local smoke (`docker compose up -d db`, `./mvnw spring-boot:run`, curl health/readiness/liveness + missing route) | PASS | Health/readiness/liveness returned UP; missing route returned safe 404 ApiError with correlationId; ECS JSON log contained `correlation_id`. |
| 2026-12-16 | GitHub Actions `verify` (run 49854076607) | PASS | Workflow green on push to main. |
