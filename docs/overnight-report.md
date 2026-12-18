# Overnight Report (SIMULATED)

**Date:** 2026-12-18  
**Repo:** `omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine` (branch `main`)

## Summary
All planned phases (1-8) were implemented in this repository as a **SIMULATED** UPI-style payment/ledger engine. No real NPCI/UPI/bank integration, no real money movement, and no compliance/production-readiness claims.

## Phases complete
| Phase | Status | Notes |
|---|---|---|
| Phase 1 - Analysis / ADRs | DONE | Assessment + ADRs 001-004. |
| Phase 2 - Foundation | DONE / TESTED | Spring Boot scaffold, Flyway V1, DB roles, safe error handling, correlation IDs, Actuator, ArchUnit, Testcontainers IT, CI. |
| Phase 3 - Users/Auth/Accounts/VPAs | DONE / TESTED | Argon2id, JWT (HS256 pinned, iss/aud/exp, <=15m), refresh rotation + reuse detection, lockout/rate limit, accounts/VPAs, OpenAPI. |
| Phase 4-5 - Ledger + Payments | DONE / TESTED | Double-entry ledger (BIGINT paise), DB triggers/constraints, atomic posting with FOR UPDATE lock ordering, transfers/funding/refunds/payment requests, idempotency, reconciliation, jqwik property test. |
| Phase 6 - Advanced (SIMULATED) | DONE / TESTED (with limits) | PENDING timeout recovery, outbox, conditional Kafka publisher/consumer + DLQ + processed_events idempotency, fraud rules/alerts, notifications, audit logs, integrity/settlement jobs, admin endpoints/dashboard, Prometheus/Grafana config. |
| Phase 7 - Testing/Performance | DONE / TESTED (local) | Chaos test (killed DB connection mid-transaction => no partial commit), real k6 run recorded, partitioning study. |
| Phase 8 - Polish | DONE | Dockerfile/full compose, backup/restore drill, threat model, ADRs, Mermaid diagrams, demo script, README, scan workflow. |

## Feature status (factual)
| Feature | Status |
|---|---|
| Money as BIGINT paise (no float/double) | IMPLEMENTED/TESTED |
| Double-entry journals, immutable/balanced DB enforcement | IMPLEMENTED/TESTED |
| Atomic tx (journal+lines+balance+txn+idempotency+outbox in one DB tx) | IMPLEMENTED/TESTED |
| SELECT ... FOR UPDATE lock ordering (ascending account id) | IMPLEMENTED/TESTED |
| Idempotency key + request hash + in-progress conflict | IMPLEMENTED/TESTED |
| Concurrent overspend prevented (₹1000, ₹800||₹700) | TESTED (Phase45LedgerPaymentIT) |
| Concurrent duplicate requests do not double-spend | TESTED |
| Concurrent refunds cannot exceed original amount | TESTED |
| jqwik property test (debits==credits, no negative balances, projection==sum) | TESTED |
| Reconciliation detects corrupted balance | TESTED |
| Simulated network timeout => PENDING, recovery settles | IMPLEMENTED/TESTED (Phase6OpsIT) |
| Kafka outbox publisher/consumer/DLQ/idempotent consumer | IMPLEMENTED/TESTED (mock KafkaTemplate + real Postgres) / SIMULATED broker |
| Fraud rules/alerts | IMPLEMENTED/TESTED (SIMULATED rules) |
| Notifications/audit/integrity/settlement | IMPLEMENTED/TESTED (SIMULATED delivery) |
| Admin dashboard/Prometheus/Grafana | IMPLEMENTED (local/SIMULATED) |
| Chaos failure test (kill DB mid-tx) | TESTED (FailureChaosIT) |
| k6 load test | TESTED/RUN (local) - see `docs/perf/report.md` |
| Backup/restore drill | TESTED/RUN (local) - see `docs/backup-restore-drill.md` |

## Real verify result
- Command: `./mvnw -o clean verify`
- Result: **BUILD SUCCESS** (2026-12-18, local)
- Totals: Surefire **22 tests, 0 failures, 0 errors, 0 skipped**; Failsafe **25 tests, 0 failures, 0 errors, 0 skipped**.

## CI
- Latest verify run (green): https://github.com/omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine/actions/runs/50359938522
- Latest security-scan run (green, report/non-blocking): https://github.com/omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine/actions/runs/50359938781
- Note: initial security-scan workflow failed due to Trivy action version/rate-limit issue; fixed in `b4ae56a`.

## Blockers
- No blocking code defects recorded. See `docs/BLOCKERS.md` (none).
- Limits (not blockers): real Kafka broker smoke not run (mock Kafka used in tests); rate limiting is per-instance in-memory; container/dependency scans are report-only.

## Next steps
- Run real Kafka broker smoke (Testcontainers Kafka) and a kill-Kafka-mid-publish chaos test.
- Add distributed rate limiting (Redis) if multi-instance needed.
- Add full container image build/scan in CI and address high/critical CVEs.
- Expand k6 scenarios (multi-account, mixed read/write, soak) and capture before/after tuning.

## Evidence
- `docs/status.md`
- `docs/perf/report.md`
- `docs/backup-restore-drill.md`
- `docs/threat-model.md`
- `docs/adr/`

## Hardening pass (2026-12-19)

### Test audit (named)
- Overspend race (₹800 vs ₹700 on ₹1000): `Phase45LedgerPaymentIT.concurrentOverspendAllowsOnlyOneSuccess` — confirmed fails when LedgerService insufficient-funds guard removed (expected 1 failure but got 0).
- Concurrent duplicate requests: `Phase45LedgerPaymentIT.concurrentDuplicateRequestsDoNotDoubleSpend` — confirmed fails when idempotency guard broken (double-spend observed, balance 30000 instead of 40000).
- Concurrent refunds: `Phase45LedgerPaymentIT.concurrentRefundsCannotExceedOriginalAmount` — strengthened (extra merchant funds so balance alone cannot mask over-refund). Confirmed fails when cap guard removed (DB constraint/flow rejects; test fails).
- Reconciliation detects corrupted balance: `Phase45LedgerPaymentIT.reconciliationDetectsManualCorruption` — detects manual balance tamper.
- jqwik invariants: `LedgerPropertyTest.randomTransfersPreserveLedgerInvariants` — property test (25 tries) for debits==credits, no negative balances, projection==sum(entries).

### Additional hardening
- Added `Phase45HardeningIT.failedPaymentLeavesNoJournalNoEntriesAndNoBalanceChange` (noRollbackFor/failed-payment audit).
- Added `AdminRoleAccessIT.nonAdminCannotAccessAdminEndpoints`.
- Fixed refund race handling to avoid 500 on DB cap race (conditional atomic increment + clean conflict path).
- Added JaCoCo report + coverage check in verify (passes).
- Added ADR 009, API versioning/secrets/partitioning docs, README "what is/isn't implemented" table.

### Not fully completed (honest)
- Real Testcontainers Kafka broker test (publish/consume/duplicate/poison DLQ, stop Kafka mid-publish): **PLANNED** (mock KafkaTemplate + real Postgres idempotency/DLQ logic test exists).
- Stop/restart Postgres container during ongoing payment load then reconcile: **PLANNED** (DB mid-transaction kill chaos test exists).
- 5-minute k6 suite (4 scenarios): **PLANNED/PARTIAL** (20s real run recorded in `docs/perf/report.md`; suite scripts not expanded to 5-min runs).
- Dependency/container scan blocking for HIGH/CRITICAL: **PARTIAL** (Trivy workflow exists; set to report/non-blocking after CI 429/action issues; ignore policy documented). Container image build+scan not added.
- Full demo script from fresh clone: **NOT RUN** in this pass.

### Verification
- `./mvnw clean verify` => BUILD SUCCESS (2026-12-19 local). Surefire 22, Failsafe 27, 0 failures, 0 errors, 0 skipped. JaCoCo coverage check passed.
