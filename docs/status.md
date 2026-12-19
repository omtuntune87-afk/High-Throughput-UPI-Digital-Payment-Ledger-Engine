# Implementation Status

This file tracks implementation status factually.  
Allowed states: **PLANNED**, **IMPLEMENTED**, **TESTED**, **SIMULATED**.

**Last updated:** 2026-12-19 (hardening addendum items 1-8 TESTED locally; CI green through item 7; item 8 CI pending)

## Summary

- Phases 1-8 implemented/tested (simulated) per earlier entries below.
- Hardening addendum items 1-8 implemented with real local evidence. CI verify green for item 5 (`a8476af`, 50473337212) and items 6-7 (`f4d9cfd`, 50478324945). Item 8 local full `./mvnw clean verify` passed (26 unit + 36 integration tests, 0 failures/errors); commit/push + CI confirmation pending.
- Remaining unresolved work (not falsely claimed done): 5-minute k6 suite for 4 scenarios, blocking HIGH/CRITICAL dependency/container-image scan gate, fresh-clone demo run.
- No real NPCI/UPI/bank integration; no production/compliance claims.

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

## Phase 3 - Users, Auth, Accounts, VPAs (DONE)
- Status: IMPLEMENTED/TESTED (2026-12-17). CI green.
- Scope: users/roles, Argon2id password hashing, JWT access tokens (HS256, iss/aud/exp validation, <=15m TTL, secret required), refresh tokens (opaque, SHA-256 hash stored), rotation with reuse detection (family revoke), login lockout, in-memory rate limiting, accounts (CUSTOMER/MERCHANT, INR, no balance column), VPAs (lowercased, strict validation, case-insensitive unique), `/api/v1` APIs, OpenAPI.
- Evidence (local, 2026-12-17): `DOCKER_HOST=unix:///Users/om/.docker/run/docker.sock ./mvnw -o verify` -> BUILD SUCCESS. Surefire: 18 tests, 0 failures, 0 errors (includes JwtServiceTest, TokenHashServiceTest, NoSecretsInLogsTest, existing foundation tests). Failsafe: 11 tests, 0 failures, 0 errors (PostgresFlywayStartupIT 3, Phase3AuthAccountIT 8).
- CI: GitHub Actions run https://github.com/omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine/actions/runs/49890800147 (head 7cfd794) conclusion=success.
- Key hardening checks covered by tests: refresh reuse revokes family; concurrent refresh same token => exactly 1 success; lockout after repeated failures; unknown-user vs wrong-password same error; VPA masked resolution/no account leak; other user's account/VPA returns 404; no secrets/passwords/tokens in error responses/log capture; OpenAPI exposes auth endpoints and bearer scheme.
- Decisions: see `docs/adr/006-auth-and-api-foundation.md` and `docs/questions-for-human.md`.
- Next step: Phase 4 (ledger core) - schema/migrations for journal_entries/journal_lines/ledger_accounts/balance projection, DB triggers for balanced+immutable journals, entry_count check, balance CHECK constraint, repositories/services with SELECT FOR UPDATE in ascending account id order, reconciliation/integrity checks, tests (including overspend race, property invariants).

## Phase 4-5 - Ledger Core + Payments (DONE)
- Status: IMPLEMENTED/TESTED (2026-12-17). CI green.
- Scope: V3 ledger core (ledger_accounts, account_balances, journal_entries, journal_lines, immutable triggers, balanced deferred trigger, entry_count check, non-negative balance trigger, seeded system accounts); V4 payments (transactions, idempotency_records, payment_requests, refunds, status history). Ledger posting service locks balance rows in ascending ledger_account_id order (`SELECT ... FOR UPDATE`), posts journal+lines+projection atomically, no network/broker calls in tx. Flows: fund (simulated), transfer, merchant payment, refund (partial), payment request create/accept/decline.
- Evidence (local, 2026-12-17): `DOCKER_HOST=unix:///Users/om/.docker/run/docker.sock ./mvnw -o verify` -> BUILD SUCCESS. Surefire: 19 tests, 0 failures, 0 errors. Failsafe: 19 tests, 0 failures, 0 errors (PostgresFlywayStartupIT 3, Phase3AuthAccountIT 9, Phase45LedgerPaymentIT 7).
- CI: https://github.com/omtuntune87-afk/High-Throughput-UPI-Digital-Payment-Ledger-Engine/actions/runs/49898836048 (head 9b78aef) success. Prior CI run 49897394727 failed due to Docker Hub auth pull issue on runner; fixed by disabling Testcontainers Ryuk and clearing stale docker auth in workflow.
- Required tests covered: ₹1000 balance with ₹800 and ₹700 parallel => exactly 1 SUCCESS, 1 FAILED, final balance correct; concurrent duplicate idempotency key does not double-spend; concurrent refunds cannot exceed original amount; jqwik property test (25 tries) preserves debits==credits, no negative balances, projection==sum(entries); reconciliation test detects manually corrupted balance.
- Decisions: see `docs/adr/007-ledger-and-payments.md`.
- Next step: Phase 6 (simulated network/PENDING recovery, outbox publisher, Kafka, fraud rules, notifications, audit, integrity job, settlement, admin endpoints/dashboard, Prometheus/Grafana).

## Phase 6 - Advanced (DONE - SIMULATED where noted)
- Status: IMPLEMENTED/TESTED locally (2026-12-18). CI green for fec711f.
- Implemented: V5 schema (fraud_alerts, audit_logs, notifications, processed_events, settlement_batches). Fraud rule evaluation (hard-limit BLOCK, velocity/amount REVIEW flags) wired into transfer. Outbox enqueue on fund/transfer/refund + scheduled simulated publisher (default). Simulated network client with timeout/success/failure; external transfer moves funds to SUSPENSE and commits PENDING on timeout; recovery scheduler/endpoint settles or releases. Admin endpoints for transaction lookup/fraud alerts/integrity mismatches/settlement run. Actuator prometheus exposure. Audit logging + notifications enqueued on fund/transfer/refund; simulated notification dispatcher. Integrity verification job + daily settlement simulation job (scheduled, simulated). Conditional Kafka outbox publisher + consumer with processed_events idempotency and DLQ send on malformed message (guarded by `ledger.kafka.enabled`). Minimal admin dashboard (`/admin-dashboard.html`) and Prometheus/Grafana observability compose/config (SIMULATED/local).
- Tests (local, 2026-12-18): `./mvnw -o clean verify` BUILD SUCCESS. Failsafe 24 (includes Phase6OpsIT timeout->PENDING->recovery and fraud hard-limit block; Phase6IntegritySettlementIT verifies notifications dispatch, integrity endpoint, settlement run, and mismatch detection; KafkaOutboxIT verifies outbox publish marks published, consumer idempotency, and DLQ on malformed message using mock KafkaTemplate + real Postgres). All tests pass.
- Remaining/limits: real broker smoke not run (Kafka path tested with mock KafkaTemplate + real Postgres; property-guarded). Kill Postgres/Kafka mid-payment covered in Phase 7.

## Phase 7 - Testing and performance (DONE - SIMULATED/local)
- Status: IMPLEMENTED/TESTED locally (2026-12-18). CI green for e48bf25.
- Implemented: `FailureChaosIT` kills in-flight Postgres transaction connection mid-write and verifies no partial journal row commits. k6 transfer script (`k6/transfer.js`) and real local k6 run recorded in `docs/perf/report.md` with machine specs/config/raw output/bottlenecks. Partitioning study documented (not applied).
- Tests (local, 2026-12-18): `./mvnw -o clean verify` BUILD SUCCESS (includes FailureChaosIT). k6 corrected run: 1770 reqs, 20s, 10 VUs, 0% failures, p95 22.92ms (local, same account pair). First k6 attempt discarded (401 due to missing token in docker command) - recorded honestly.
- Limits: chaos test uses direct SQL transaction kill (simulated DB failure), not full app-process kill. Load test is local/small and serializes on same account pair.

## Phase 8 - Polish (DONE - SIMULATED where noted)
- Status: IMPLEMENTED/TESTED locally (2026-12-18). Verify CI green (run 50359938522, b4ae56a). Security-scan green (run 50359938781).
- Implemented: `Dockerfile` + `docker-compose.full.yml` (full-stack local), `.dockerignore`, demo script (`scripts/demo.sh`), backup/restore drill recorded (`docs/backup-restore-drill.md`), threat model (`docs/threat-model.md`), Mermaid diagrams (`docs/diagrams.md`), ADR 008, README with accurate CI badge and SIMULATED disclaimer, security scan workflow (`.github/workflows/security-scan.yml`, Trivy fs scan report).
- Limits: image not built in CI; Trivy scan reports but does not fail build (educational). No real NPCI/UPI/bank integration.

## Hardening pass (2026-12-19)
- Status: PARTIALLY COMPLETE (factual).
- Done/Tested: audited named tests (overspend race, concurrent duplicates, concurrent refunds, reconciliation corruption, jqwik invariants) and confirmed failure when guarded logic removed (temporary break/restore). Strengthened refund-cap test to prevent balance masking. Added `Phase45HardeningIT.failedPaymentLeavesNoJournalNoEntriesAndNoBalanceChange` and `AdminRoleAccessIT.nonAdminCannotAccessAdminEndpoints`. Fixed refund race to return clean conflict (no 500 from DB cap race). JaCoCo report+check added (verify passes). ADR 009 + API versioning/secrets/partitioning docs + README what-is/is-not table added.
- PLANNED (not completed): real Testcontainers Kafka broker test (publish/consume/duplicate/poison DLQ, stop Kafka mid-publish/outbox retry proof); stop/restart Postgres during ongoing payment load then reconcile; 5-minute k6 suite for all 4 scenarios; blocking HIGH/CRITICAL dependency+container image scan gate; full demo script run from fresh clone.
- Verification (local, 2026-12-19): `./mvnw clean verify` BUILD SUCCESS. Surefire 22, Failsafe 27, 0 failures, 0 errors, 0 skipped. JaCoCo check passed.
- Next step: implement remaining PLANNED hardening items (real Kafka broker Testcontainers test, restart-Postgres-during-payments chaos test, 5-min k6 suite, blocking scan+container gate, fresh-clone demo run), then push and confirm CI green.

## Hardening addendum (2026-12-19)

### Addendum item 1 - no generated Spring Security user (TESTED)
- `spring.autoconfigure.exclude` now excludes `org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration`; no startup generated-password log for the default user.
- Test: `DefaultSecurityUserDisabledIT.contextHasNoDefaultSpringSecurityUser` asserts no `UserDetailsService` bean and no `inMemoryUserDetailsManager` bean.
- Evidence (local): targeted Failsafe run, 1 test, 0 failures/errors.
- CI note: first verify run (50366769212) was red from `AdminRoleAccessIT.clean()` FK delete ordering (pre-existing test-isolation bug). Fixed cleanup order without weakening assertions; after a second ordering fix, verify run 50367508971 was green.
- Next step: item 2 (springdoc disabled by default, enabled only in the `dev` profile).

### Addendum item 2 - springdoc disabled by default (TESTED)
- `application.yml` sets `springdoc.api-docs.enabled=false` and `springdoc.swagger-ui.enabled=false`; `application-dev.yml` enables both only for the `dev` profile.
- Tests: `SpringDocDisabledIT` asserts 404 for `/v3/api-docs`, `/swagger-ui/index.html`, `/swagger-ui.html`; `SpringDocDevEnabledIT` (profiles `test,dev`) asserts 200 for docs and Swagger UI. `Phase3AuthAccountIT` now uses the dev profile for its existing OpenAPI assertion.
- Evidence (local): targeted Failsafe run of these 3 classes, 11 tests, 0 failures/errors. CI verify run 50367994181 green.
- Next step: item 3 (jqwik 500 tries + concurrent transfers/refunds/failed payments + injected-bug proof).

### Addendum item 3 - jqwik 500 tries with concurrent/refund/failed-payment generation (TESTED)
- `LedgerPropertyTest` now uses `@Property(tries = 500)` and generates a mix of transfers (including a concurrent pair), refunds bounded by the original transfer, and failed payments; all writes use the restricted `ledger_app` role.
- Invariants checked after each try: journals balanced, no negative customer balance, balance projection equals sum of entries, failed payments post no journal, refunds never exceed original transfer.
- Evidence (local): `./mvnw -o -Dtest=LedgerPropertyTest -DfailIfNoSpecifiedTests=false test` -> 500 tries / 500 checks, 0 failures/errors (last passing run 549.5s). An injected bug that skipped the balance projection update failed property with `[projection must equal the sum of entries]` (tries=20 proof run, 1 failure); the bug was removed and the 500-try run passed again. CI verify run 50471596113 green.
- Next step: item 4 (one property disables all schedulers in tests, covering tests opt in).

### Addendum item 4 - schedulers gated by one property (TESTED)
- `SchedulingConfig` (already present) gates `@EnableScheduling` on `ledger.scheduling.enabled`; `application-test.yml` sets it to `false` (and also disables the individual ops scheduler), so outbox/recovery/settlement/integrity jobs never run in normal tests or against a stopped container.
- Tests: `SchedulingDisabledIT` asserts no `ScheduledAnnotationBeanPostProcessor` bean by default; `SchedulingEnabledIT` opts in with `ledger.scheduling.enabled=true` and asserts the processor plus outbox, recovery and ops scheduler beans are present.
- Evidence (local): targeted Failsafe run of both classes, 2 tests, 0 failures/errors. CI verify run 50472424694 green.
- Next step: item 5 (restricted `ledger_app` role in all ITs, immutability/unbalanced-journal proof).

### Addendum item 5 - least-privilege ledger_app in integration tests (TESTED)
- `V6__restrict_ledger_app_privileges.sql` revokes UPDATE/DELETE on `ledger.journal_entries` and `ledger.journal_lines` and grants only SELECT/INSERT to `ledger_app`; test bootstrap and Docker role init document the same production-style setup.
- All ITs use `ledger_app` through `PostgresIntegrationTest`; `PostgresFlywayStartupIT` role-separation checks now use the app role for application-level assertions. `FailureChaosIT` still uses an admin connection only to terminate a backend (refactored in item 6).
- Tests: `RestrictedLedgerRoleIT` asserts `current_user = ledger_app`, UPDATE/DELETE on posted journal rows fail, and an unbalanced journal fails at commit.
- Evidence (local): targeted Failsafe run of `RestrictedLedgerRoleIT` + `PostgresFlywayStartupIT`, 6 tests, 0 failures/errors.
- Next step: item 6 (`FailureChaosIT` shared setup, Postgres stop/restart during in-flight payment, reconcile, same Idempotency-Key retry).

### Addendum item 6 - Postgres restart during in-flight payment (TESTED)
- `FailureChaosIT` uses a dedicated Testcontainers Postgres container with a fixed published port (required so Docker stop/start preserves the JDBC URL). It holds the payer balance row with `FOR UPDATE`, starts the transfer on another thread, waits until `pg_stat_activity` shows it blocked on a lock, then stops and restarts the same Postgres container (Docker stop/start, preserving its data) without rebuilding the Spring context.
- After restart: the test waits for direct DB readiness and for the application's Hikari/JdbcTemplate connection to recover, then asserts reconciliation has no mismatches. Retrying the same `Idempotency-Key` yields one SUCCESS, one transaction, and one TRANSFER journal; replaying the same key returns the same transaction id without moving money again.
- Evidence (local): `./mvnw -o -Dit.test=FailureChaosIT test-compile failsafe:integration-test failsafe:verify` => 1 test, 0 failures, 0 errors. Included in full `./mvnw clean verify` => BUILD SUCCESS (26 unit + 36 integration tests, 0 failures, 0 errors).
- Next step: item 7 (real Testcontainers Kafka broker IT + labelled fast mock unit tests).

### Addendum item 7 - Real Kafka broker IT + fast mock tests (TESTED)
- `KafkaOutboxPublisher` now publishes outside a database transaction and waits for broker acknowledgement (`send(...).get(timeout)`) before marking an outbox row published; broker failures leave the row unpublished for the next poll (at-least-once). `LedgerEventConsumer` no longer wraps consumption in a Spring transaction because the DLQ send is network I/O; the `processed_events` insert uses `ON CONFLICT DO NOTHING` for idempotent duplicate handling.
- Real broker IT (`KafkaOutboxIT`, Testcontainers `apache/kafka-native:3.8.0`) covers: outbox publish -> consumer processed event row; duplicate Kafka delivery does not create a second `processed_events` row; malformed message lands in `ledger.events.dlq`; broker stop makes publish fail and leaves the event unpublished, broker restart + publisher retry publishes it and the consumer processes it.
- Fast mock unit tests retained/added (JUnit `@Tag("fast")`): `KafkaOutboxPublisherMockTest` (mark-published only after ack; broker failure leaves unpublished) and `LedgerEventConsumerMockTest` (duplicate skip; malformed message DLQ).
- Boot 4 wiring fix (required for real broker test): added `spring-boot-starter-kafka` and corrected the Kafka auto-config exclusion to `org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration`.
- Evidence (local): `./mvnw -o -Dtest='KafkaOutboxPublisherMockTest,LedgerEventConsumerMockTest' -DfailIfNoSpecifiedTests=false test` => 4 tests, 0 failures. `./mvnw -o -Dit.test=KafkaOutboxIT test-compile failsafe:integration-test failsafe:verify` => 3 tests, 0 failures. Full `./mvnw clean verify` => BUILD SUCCESS (26 unit + 36 integration tests, 0 failures, 0 errors). CI verify for commit `f4d9cfd` green (run 50478324945).
- Next step: item 8 (configure Mockito as a Java agent in Maven Surefire/Failsafe to remove dynamic-attach warning).

### Addendum item 8 - Mockito Java agent configured (TESTED)
- Added `maven-dependency-plugin` `properties` goal and configured Surefire/Failsafe `argLine` to `-javaagent:${org.mockito:mockito-core:jar} @{argLine}` so Mockito is loaded as an agent (keeps JaCoCo's injected `@{argLine}`).
- Evidence (local): `./mvnw -o -Dtest='KafkaOutboxPublisherMockTest,LedgerEventConsumerMockTest' -DfailIfNoSpecifiedTests=false test` showed no Mockito self-attach/dynamic-agent warning. Full `./mvnw clean verify` => BUILD SUCCESS (26 unit + 36 integration tests, 0 failures, 0 errors); log contained zero Mockito self-attach/dynamic-agent warnings.
- Next step: final docs/report update (`docs/overnight-report.md`, README/status consistency), then commit/push/confirm CI green. Unresolved earlier work remains: 5-minute k6 suite for 4 scenarios, blocking HIGH/CRITICAL dependency/container-image scan gate, fresh-clone demo run.
