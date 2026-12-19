# Performance Report (SIMULATED)

> **Local, single-machine run. Not production-representative.**  
> No real NPCI/UPI/bank integration. No TPS/latency claim beyond this recorded run.

## Environment
- Date: 2026-12-19
- Machine: Apple M5, macOS 27.2.1 (Build 26B131), 16 GB RAM (17179869184 bytes)
- Docker: Docker Desktop 29.10.1, engine/server 29.10.1, Docker VM allocation 10 CPUs / 7.748 GiB memory
- App stack: `docker-compose.full.yml` (app in Docker container + Postgres 16-alpine container)
- Postgres settings: default `postgres:16-alpine` image settings (no custom tuning in compose)
- App rate limit: disabled for benchmark via env (`AUTH_RATE_LIMIT_ENABLED=false`) in `.env` copied from `.env.example`
- k6: `grafana/k6:0.49.0` (`docker run --rm -v $PWD/k6:/scripts grafana/k6:0.49.0 run -e BASE_URL=http://host.docker.internal:8080 /scripts/benchmark.js`)
- k6 script version: `k6/benchmark.js` (commit contains this script). Raw output: `docs/perf/k6-5min-raw.txt`.

## Scenarios (5 minutes each, sequential)
1. `successful_transfers` — 5 VUs, 5m, 1 paise transfer with unique Idempotency-Key.
2. `concurrent_overspend` — 10 VUs, 5m, 80000 paise transfer against 100000 paise funded account (only one can succeed; others must be 409).
3. `duplicate_idempotency` — 5 VUs, 5m, same Idempotency-Key replayed (expects same 201 response).
4. `hot_account_contention` — 20 VUs, 5m, many 1 paise transfers from same source account (unique keys).
5. `mixed_read_write` — 10 VUs, 5m, ~2/3 transfers + 1/3 balance reads.

## Raw k6 result (from `docs/perf/k6-5min-raw.txt`)
- Total duration: 25m40.4s (includes setup; 5 scenarios x 5m sequential)
- Iterations: 345,565 complete, 0 interrupted
- HTTP requests: 345,583 total, **224.35 req/s** (overall average across full run including scenario gaps/setup)
- Data received/sent: 213 MB / 249 MB

### Latency (http_req_duration, aggregate over whole run)
- avg: 4.59 ms
- min: 0 s (includes failed/zero-response cases)
- med (p50): 4.32 ms
- p(90): 7.23 ms
- p(95): 8.63 ms
- max: 149.51 ms
- p(99): **not exported** by default k6 text summary (not recorded). p90/p95/max recorded above.

`expected_response:true` subset: avg 6.53 ms, med 6.22 ms, p(90) 9.40 ms, p(95) 10.42 ms, max 149.51 ms.

### Error/check outcomes (aggregate)
- `http_req_failed`: 70.86% (244,903 failed / 100,680 expected-response). Note: k6 counts HTTP 4xx/5xx as failed by default; the overspend scenario intentionally produces 409s.
- `checks`: 29.13% passed (100,680 / 345,583)
- `transfer_ok` (successful_transfers scenario): **100.00%** (25,950 / 25,950) ✓
- `overspend_expected` (201 or 409): **99.99%** (50,627 / 50,630) — 3 unexpected responses
- `duplicate_same_response` (same 201 body): **92.86%** (24,085 / 25,935) — 1,850 did not return same 201
- `hot transfer 201 or 409`: **0%** (0 / 189,605) — all checks failed in this scenario
- `balance 200` (mixed read): **0%** (0 / 17,817) — all checks failed in this scenario
- `mixed transfer 201`: **0%** (0 / 35,628) — all checks failed in this scenario

## Interpretation (honest)
- The successful transfer scenario (5 VUs, 5m) completed with 100% 201 responses.
- The overspend scenario produced the expected 201/409 pattern in 99.99% of checks (3 unexpected out of 50,630).
- The duplicate-idempotency scenario returned 201 with the same body for 92.86% of replays; 1,850 replays did not match that check (indicates failures/timeouts under load, not proven double-spend).
- The hot-account-contention and mixed-read/write scenarios showed 0% check pass (all requests in those scenarios failed the expected-status checks). This indicates saturation/failure under this load profile on a single local Dockerized app+Postgres (7.748 GiB Docker VM). The app remained up (`/actuator/health` UP) and later reported `Integrity check OK: no balance mismatches`.
- Overall aggregate throughput (224.35 req/s) is a whole-run average including expected 409 failures and degraded scenarios; it is **not** a claimed sustainable successful-transfer TPS.

## Bottlenecks observed
- Single Postgres instance + single app instance in Docker Desktop VM (7.748 GiB) saturated during heavier contention/mixed scenarios.
- Connection/latency spikes observed (max 149.51 ms; connect max 11.24 s in aggregate).
- Outbox/notification schedulers were active during the run (log noise/work visible), adding background DB load.
- No Postgres/app tuning, no connection-pool tuning, no horizontal scaling.

## How to rerun
```bash
cp .env.example .env
docker compose -f docker-compose.full.yml up -d --build
# wait for http://localhost:8080/actuator/health
docker run --rm -i -v "$PWD/k6:/scripts" grafana/k6:0.49.0 run \
  -e BASE_URL=http://host.docker.internal:8080 /scripts/benchmark.js
```
