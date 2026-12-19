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
| Chaos failure test (Postgres stop/restart during in-flight payment) | TESTED (FailureChaosIT, Docker stop/start, same data volume) |
| k6 load test | TESTED/RUN (local, 20s) - see `docs/perf/report.md` (5-min 4-scenario suite NOT run) |
| Backup/restore drill | TESTED/RUN (local) - see `docs/backup-restore-drill.md` |

## Real verify result (latest local)
- Command: `./mvnw clean verify`
- Result: **BUILD SUCCESS** (2026-12-19, local)
- Totals: Surefire **26 tests, 0 failures, 0 errors, 0 skipped**; Failsafe **36 tests, 0 failures, 0 errors, 0 skipped**. JaCoCo coverage check passed.

## CI
- Latest verify run (green, commit `f4d9cfd`): https://github.com/omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine/actions/runs/50478324945
- Latest security-scan run (green, report/non-blocking): https://github.com/omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine/actions/runs/50478324982
- Note: initial security-scan workflow failed earlier due to Trivy action version/rate-limit issue; fixed in `b4ae56a`. Scan remains report-only (not a blocking HIGH/CRITICAL gate).

## Blockers / unresolved work
- No blocking code defects recorded in `docs/BLOCKERS.md`.
- Unresolved (honest): 5-minute k6 suite for 4 scenarios not run (only 20s run recorded); no blocking HIGH/CRITICAL dependency/container-image scan gate; fresh-clone demo script not executed in this pass.
- Limits: SIMULATED only (no real NPCI/UPI/bank/PSP). Rate limiting is per-instance in-memory. Kafka tested with Testcontainers/local broker only.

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

### Not fully completed before addendum (honest)
- Real Testcontainers Kafka broker test (publish/consume/duplicate/poison DLQ, stop Kafka mid-publish): was **PLANNED** at this point.
- Stop/restart Postgres container during ongoing payment load then reconcile: was **PLANNED** at this point.
- 5-minute k6 suite (4 scenarios): **PLANNED/PARTIAL** (20s real run recorded in `docs/perf/report.md`; suite scripts not expanded to 5-min runs).
- Dependency/container scan blocking for HIGH/CRITICAL: **PARTIAL** (Trivy workflow exists; report/non-blocking; ignore policy documented). Container image build+scan not added.
- Full demo script from fresh clone: **NOT RUN** in this pass.

### Verification (this pass)
- `./mvnw clean verify` => BUILD SUCCESS (2026-12-19 local). Surefire 22, Failsafe 27, 0 failures, 0 errors, 0 skipped. JaCoCo coverage check passed.

## Hardening addendum (2026-12-19, items 1-8)

Completed and verified locally (SIMULATED):
- Item 1: disabled Boot default generated security user (`UserDetailsServiceAutoConfiguration` excluded); context test proves no default user.
- Item 2: Springdoc disabled by default; dev-profile test proves `/v3/api-docs` and Swagger UI exposed only when `dev` is active.
- Item 3: jqwik property test set to 500 tries (and added concurrent transfer/refund/failed-payment/no-journal invariants). Evidence: `LedgerPropertyTest` 500 tries passed; an injected bug (skip balance projection) failed as expected, then was removed and 500-try run passed.
- Item 4: `ledger.scheduling.enabled` master property gates outbox/recovery/ops schedulers; disabled-by-default test and enabled-with-master test.
- Item 5: real Flyway migration `V6__restrict_ledger_app_privileges.sql` revokes UPDATE/DELETE on posted journal tables for `ledger_app`; integration tests prove restricted role, immutability, and commit-time unbalanced-journal rejection.
- Item 6: `FailureChaosIT` restarts Postgres (Docker stop/start, same data volume) during an in-flight locked transfer; after restart reconciliation has no mismatches and same Idempotency-Key retry yields one SUCCESS / one transaction / one journal; replay returns same transaction.
- Item 7: real Testcontainers Kafka broker IT (`apache/kafka-native:3.8.0`) covers publish/consume, duplicate delivery idempotency (`processed_events`), malformed-message DLQ, and broker restart leaving outbox unpublished until retry succeeds. Fast mock tests retained (`@Tag("fast")`). Publisher waits for broker ack outside DB transaction; consumer no longer wraps DLQ network send in a DB transaction.
- Item 8: Mockito configured as Surefire/Failsafe Java agent (`-javaagent:${org.mockito:mockito-core:jar} @{argLine}`) with dependency-plugin properties; self-attach warning removed.

Verification:
- Final local: `./mvnw clean verify` => BUILD SUCCESS (2026-12-19). Surefire 26, Failsafe 36, 0 failures, 0 errors, 0 skipped. JaCoCo check passed.
- CI green: item 5 `a8476af` verify 50473337212; items 6-7 `f4d9cfd` verify 50478324945; item 8 `4f29ec9` verify 50480665991.

## Final pass (2026-12-19)

- Reconciliation: real admin/IntegrityService/LedgerRepository path tested after superuser corruption; break-test failed when mismatches ignored (`expected false but was true`), then restored and passed.
- Role proof: shared IT base asserts `ledger_app` and DELETE-on-transactions denial; V7 migration enforces delete denial; ArchUnit rule blocks SpringBootTest classes bypassing shared base (allowlist: FailureChaosIT, PostgresFlywayStartupIT).
- CI duration: verify runs ~9m19s–11m56s (all <15m). 500 jqwik tries retained on push.
- Scans: pinned Trivy/actions; blocking dep+image HIGH/CRITICAL scans; Docker image built/scanned in CI; `.trivyignore` entries justified+expiry (upstream pebble only); Dependabot for Maven/Actions. CI security-scan green on 77d2904 (50490578776).
- Benchmarks (before+after): 5-minute scenarios run on docker-compose.full.yml (local, single-machine). Before (`docs/perf/k6-5min-raw.txt`) showed 0% hot/mixed due to k6 script bug (setup JWT reused past 15m TTL; fixed by per-VU login, no rate-limit/security weakening). After (`docs/perf/k6-5min-after-raw.txt`, with `--summary-trend-stats`): success 99.99% (24141/24143), overspend 100% (51662/51662), duplicate 100% (25151/25151), hot 44.60% 201/409 (83390/187013), mixed balance 0% (0/17439) and mixed transfer 0% (0/34874). p50 3.33ms, p95 8.42ms, p99 10.98ms (expected_response p99 11.72ms). Hot/mixed after-fix failures are genuine local saturation (Hikari pool exhaustion evidence, single-row lock contention, 1 app + 1 Postgres Docker Desktop VM 7.748GiB); isolated 20-VU/15s hot probe after run passed 0% http_req_failed.
- Fresh-clone demo: ran from fresh clone after fixing refund path/user_roles schema bug; output saved to `docs/demo-output.md`.
- Polish: LICENSE/CONTRIBUTING/SECURITY/issue templates added; README/docs updated honestly.

Still unresolved / caveats (do not claim done):
- Hot-account/mixed k6 scenarios saturate this local single-machine Docker stack (Hikari pool 10 / single Postgres / row-lock contention). Not a production TPS/latency claim.
- p99 exported for after-run only (before run lacked `--summary-trend-stats`); both raw outputs kept.
- No real NPCI/UPI/bank/PSP integration; no production readiness/compliance claim.

## Final fixes (2026-12-19, post-rerun)

- Mixed-only fresh-stack 5m run: 99.99% (223027/223048), p99 47.93ms (`docs/perf/k6-mixed-only.txt`).
- Hot-only fresh-stack 5m run: 99.99% (135496/135508), p99 125.82ms (`docs/perf/k6-hot-only.txt`).
- 60s post-hot recovery: health UP, balance 200, transfer 201. DB lock sample showed expected FOR UPDATE row-lock waits; no idle-in-transaction leak observed.
- Added Hikari connection init SQL (`lock_timeout=2s`, `statement_timeout=10s`) + `DbTimeoutConfigIT`.
- `.trivyignore` re-reviewed; expiries set future (2027-03-31); CI step fails expired/missing-justification entries (`scripts/check-trivyignore.py`).
- `.env.example` rate limiting restored to enabled; `.env.bench` added for benchmark-only runs; docs updated.
- Evidence supports local-stack saturation explanation for prior combined-run degradation; not a production claim.
