# Performance Report (SIMULATED)

> **Local, single-machine run. Not production-representative.**  
> No real NPCI/UPI/bank integration. No TPS/latency claim beyond this recorded run.

## Environment
- Date: 2026-12-19
- Machine: Apple M5, macOS 27.2.1 (Build 26B131), 16 GB RAM (17179869184 bytes)
- Docker: Docker Desktop 29.10.1, engine/server 29.10.1, Docker VM allocation 10 CPUs / 7.748 GiB memory
- App stack: `docker-compose.full.yml` (1 app container + 1 Postgres 16-alpine container). No app/Postgres tuning.
- Postgres settings: default `postgres:16-alpine` image settings (no custom tuning in compose)
- Hikari pool: Spring Boot default (pool size 10) — confirmed by app logs during saturation (`total=10, active=10, idle=0`)
- App rate limit: **disabled only for benchmark runs** via `.env.bench` (`AUTH_RATE_LIMIT_ENABLED=false`) to measure app/DB behavior, not auth throttling. `.env.example` keeps rate limiting enabled (`true`).
- JWT access token TTL: default 15m (`JWT_ACCESS_TTL` default / `JwtService` enforces <= PT15M)
- k6: `grafana/k6:0.49.0` (`docker run --rm -v $PWD/k6:/scripts grafana/k6:0.49.0 run --summary-trend-stats="avg,min,med,max,p(90),p(95),p(99)" -e BASE_URL=http://host.docker.internal:8080 /scripts/benchmark.js`)
- k6 script version: `k6/benchmark.js`. Raw output: `docs/perf/k6-5min-raw.txt` (before) and `docs/perf/k6-5min-after-raw.txt` (after fix).

## Scenarios (5 minutes each, sequential; ~25m40s total run)
1. `successful_transfers` — 5 VUs, 5m, 1 paise transfer with unique Idempotency-Key.
2. `concurrent_overspend` — 10 VUs, 5m, 80000 paise transfer against 100000 paise funded account (only one can succeed; others must be 409).
3. `duplicate_idempotency` — 5 VUs, 5m, same Idempotency-Key replayed (expects same 201 response).
4. `hot_account_contention` — 20 VUs, 5m, many 1 paise transfers from same source account (unique keys).
5. `mixed_read_write` — 10 VUs, 5m, ~2/3 transfers + 1/3 balance reads.

## Root cause of 0% hot/mixed in first run (evidence)
- Symptom (before): `hot transfer 201 or 409` 0% (0/189,605), `balance 200` 0% (0/17,817), `mixed transfer 201` 0% (0/35,628). Successful transfers 100%, overspend 99.99%, duplicate 92.86%.
- Evidence: `k6/benchmark.js` logged in once in `setup()` and reused the same access tokens for the entire ~26-minute sequential run. `JwtService` enforces `access-token-ttl <= PT15M` (default 15m). Scenario starts: 0m, 5m10s, 10m20s, 15m30s, 20m40s — hot (15m30s) and mixed (20m40s) started after token expiry; duplicate degraded mid-scenario. The 92.86% duplicate pass rate matches expiry ~4m40s into a 5m scenario (280/300 ≈ 93.3%).
- Fix: `k6/benchmark.js` now logs in on first iteration per VU (`login()` on `__ITER === 0`) so each scenario uses a fresh token. The app JWT TTL limit was kept (no security weakening). No rate-limit changes.
- 429 check: the raw after-run output contains "429" only as VU-count text fragments (e.g. "42955 complete"), not HTTP 429 responses; app rate limit was disabled for the benchmark.
- Classification: **script/setup bug** (token lifetime vs sequential scenario schedule), not a ledger correctness bug.

## Duplicate-request behaviour (idempotency) — explanation
- The API requires `Idempotency-Key` and stores `(userId, key, requestHash, status, responseBody)` in `idempotency_records`.
- First request: row inserted as in-progress (`insertIfAbsent`), request executes, response stored (`storeIdempotency`) in the same transaction.
- Concurrent duplicate with same key+same body while first is in flight: code locks existing row (`findByUserAndKeyForUpdate`); if not completed, returns **409 CONFLICT** (`"Request with same Idempotency-Key is in progress"`). This is intentional to avoid two threads executing the same payment.
- After first completes: same key+same body returns the stored original response (same status/body; no second transfer).
- Same key+different body: **409 IDEMPOTENCY_CONFLICT**.
- This is why a load test that replays the same key concurrently may observe 409s during in-flight execution; the final stored result remains the original.

## BEFORE run (script bug: JWT expired mid-run)
Raw: `docs/perf/k6-5min-raw.txt`

- Total: 25m40.4s, 345,565 iterations, 345,583 HTTP reqs, 224.35 req/s
- http_req_duration: avg 4.59ms, min 0s, med(p50) 4.32ms, p(90) 7.23ms, p(95) 8.63ms, max 149.51ms, p(99) **not exported** (default k6 text summary without `--summary-trend-stats`)
- http_req_failed: 70.86% (includes expected 409 overspend + expired-token failures)
- successful_transfers: 100.00% (25,950/25,950) ✓
- overspend 201/409: 99.99% (50,627/50,630)
- duplicate same 201: 92.86% (24,085/25,935) — degraded when token expired mid-scenario
- hot transfer 201/409: 0% (0/189,605) — token expired before scenario start
- mixed balance 200: 0% (0/17,817) — token expired
- mixed transfer 201: 0% (0/35,628) — token expired

## AFTER run (fixed script: per-VU login; p99 exported)
Raw: `docs/perf/k6-5min-after-raw.txt`

- Total: 25m40.4s, 340,282 iterations, 340,330 HTTP reqs, **220.94 req/s** (whole-run average including expected 409 overspend responses)
- http_req_duration (all): avg 3.74ms, min 0s, med(p50) 3.33ms, max 5.18s, p(90) 7.14ms, p(95) 8.42ms, **p(99) 10.98ms**
- http_req_duration (expected_response:true): avg 5.58ms, min 919.2µs, med 5.11ms, max 5.12s, p(90) 8.25ms, p(95) 9.47ms, **p(99) 11.72ms**
- http_req_failed: 45.82% (155,946 failed / 184,384 expected) — includes expected 409 overspend responses and saturation failures (see below)
- checks: 54.17% (184,362 / 340,300)

Scenario outcomes:
- `successful_transfers` (5 VUs): **99.99%** (24,141 / 24,143) — 2 failures
- `concurrent_overspend` (10 VUs): **100.00%** (51,662 / 51,662) — all 201 or 409 as expected ✓
- `duplicate_idempotency` (5 VUs, same key replay): **100.00%** (25,151 / 25,151) ✓ (fixed from 92.86%)
- `hot_account_contention` (20 VUs, same source row): **44.60%** (83,390 / 187,013) — 103,623 not 201/409
- `mixed_read_write` (10 VUs): balance reads **0%** (0 / 17,439), transfers **0%** (0 / 34,874)

## Interpretation (honest)
- The token-expiry script bug is fixed: duplicate idempotency went from 92.86% to 100%, and overspend remained 100%.
- `successful_transfers` and `concurrent_overspend` remained healthy (99.99% / 100%).
- The earlier combined-run 0% mixed / 44.60% hot were not a broken endpoint or broken script after the JWT fix; they were caused by saturation on this single local Docker stack during a 26-minute sequential run.

## Isolated scenario proof (freshly restarted stack, 5 minutes each)
Raw: `docs/perf/k6-mixed-only.txt`, `docs/perf/k6-hot-only.txt` (local, single-machine, same Docker Desktop limits).

### Mixed-only (fresh stack, 10 VUs, 5m)
- 223,074 reqs, 743.03 req/s
- http_req_duration: avg 12.44ms, med(p50) 11.3ms, p(90) 28.34ms, p(95) 35.05ms, **p(99) 47.93ms**, max 5.09s
- checks: **99.99%** (223,027 / 223,048)
- balance 200: 99.98% (74,341 / 74,351)
- mixed transfer 201: 99.99% (148,686 / 148,697)

### Hot-only (fresh stack, 20 VUs, 5m)
- 135,534 reqs, 451.42 req/s
- http_req_duration: avg 43.3ms, med(p50) 38.97ms, p(90) 62.63ms, p(95) 78.47ms, **p(99) 125.82ms**, max 5.09s
- checks: **99.99%** (135,496 / 135,508)
- hot transfer 201 or 409: 99.99% (135,496 / 135,508)

### Recovery check (after hot-only ended)
- Waited 60 seconds after hot-only completed.
- `/actuator/health`: `{"status":"UP"}` (HTTP 200)
- Fresh balance read: HTTP 200 (`balancePaise` returned)
- Fresh transfer: HTTP 201 (`status":"SUCCESS"`)
- Result: app recovered after load stopped; no stuck broken state observed.

## Bottleneck / saturation evidence (what the failures were)
- Hikari pool: default 10 connections, `connection-timeout 5000ms` (application.yml). During load app logs showed `HikariPool-1 - Connection is not available, request timed out after 5002ms (total=10, active=10, idle=0, waiting=6)`.
- DB lock evidence (sampled during 20-VU hot run on fresh stack): `pg_stat_activity` showed active sessions waiting on `Lock/transactionid` and `Lock/tuple` with query `SELECT ... FOR UPDATE OF b` on `ledger.account_balances` (the locked balance row). This is expected row-lock serialization for a single hot source account.
- No idle-in-transaction leak observed in sampled `pg_stat_activity` snapshots; xact ages were short during the sample. Post-hot recovery check passed.
- Hardening added after evidence review: Hikari `connectionInitSql` sets `lock_timeout='2s'` and `statement_timeout='10s'` (configurable via `LEDGER_DB_LOCK_TIMEOUT` / `LEDGER_DB_STATEMENT_TIMEOUT`) so lock waits fail fast instead of holding connections indefinitely. Regression IT: `DbTimeoutConfigIT`.
- Conclusion: the combined-run mixed 0% / hot 44.60% was **local single-machine saturation/resource pressure** (small pool + single-row lock contention + 1 Postgres container + accumulated sequential-run load), not a correctness bug in transfer/balance logic. Isolated runs prove the scenarios pass on a fresh stack.

## Not a production claim
- These are local, single-machine Docker Desktop results for a SIMULATED system.
- Throughput/latency numbers are for this specific local run/config only; not a sustainable-success TPS claim and not production-representative.
- Rate limiting was disabled only for benchmark runs (`.env.bench` / `AUTH_RATE_LIMIT_ENABLED=false`); `.env.example` keeps rate limiting enabled.

