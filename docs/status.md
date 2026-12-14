# Implementation Status

This file tracks implementation status factually.  
Allowed states: **PLANNED**, **IMPLEMENTED**, **TESTED**, **SIMULATED**.

**Last updated:** 2026-12-14 (Phase 1 documentation only)

## Summary

- Repository assessed: empty clone, empty old project folder.
- Phase 1 documentation created.
- No application code, no migrations, no tests executed.

## Phase status

| Phase | Status | Notes |
|---|---|---|
| Phase 1 - Analysis / ADRs | IMPLEMENTED (docs only) | Assessment, status tracker, and ADRs 001-004 created. No code. |
| Phase 2 - Foundation | PLANNED | Project skeleton, Docker Compose Postgres, Flyway, errors/logging, CI, secret handling. |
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
| Maven/Spring Boot project skeleton | PLANNED | Not started. |
| Docker Compose (PostgreSQL) | PLANNED | Not started. |
| Flyway migrations | PLANNED | Not started. |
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
| Test suite (`./mvnw verify`) | PLANNED | No build exists yet; no tests run. |
| Performance/load report | PLANNED | No benchmarks run; no numbers invented. |

## Verification log

| Date | Command | Result | Notes |
|---|---|---|---|
| 2026-12-14 | N/A | N/A | Phase 1 documentation only; no application build/tests to run. |
