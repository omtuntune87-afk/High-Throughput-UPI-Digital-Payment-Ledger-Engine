# Phase 7 Performance Report (SIMULATED)

**Date:** 2026-12-18  
**Scope:** Local k6 load test against transfer API (simulated UPI-style ledger). Not a production benchmark.

## Machine / environment
- Host: Apple M5 (arm64), 16 GB RAM (`hw.memsize=17179869184`)
- OS: Darwin 27.2.0 (arm64)
- Java: 25 (project toolchain)
- DB: PostgreSQL 16-alpine via `docker compose` (single local container)
- App: Spring Boot app run locally (`./mvnw -o spring-boot:run`) with local Postgres
- Load tool: `grafana/k6` Docker image (`docker run --rm grafana/k6 ...`)

## Config
- Endpoint: `POST /api/v1/payments/transfer`
- Scenario: 10 VUs, 20s duration, 0.1s sleep per iteration
- Payload: transfer 1 paise from one funded account to one VPA (same account pair)
- Idempotency-Key: unique per VU+iteration (`${__VU}-${__ITER}-${Date.now()}`)
- Auth: valid user JWT (fresh login token)
- Rate limit: raised for local run (`LEDGER_SECURITY_RATE_LIMIT_AUTH_REQUESTS_PER_MINUTE=100000`)
- Seed: 2 users, 2 accounts, 2 VPAs, source funded with 10,000,000 paise

## Raw k6 output (corrected run)

```
  █ TOTAL RESULTS 

    checks_total.......: 1770    88.23798/s
    checks_succeeded...: 100.00% 1770 out of 1770
    checks_failed......: 0.00%   0 out of 1770

    ✓ status 201

    HTTP
    http_req_duration..............: avg=12.2ms   min=4.92ms   med=10.63ms  max=54.32ms  p(90)=18.06ms  p(95)=22.92ms 
      { expected_response:true }...: avg=12.2ms   min=4.92ms   med=10.63ms  max=54.32ms  p(90)=18.06ms  p(95)=22.92ms 
    http_req_failed................: 0.00%  0 out of 1770
    http_reqs......................: 1770   88.23798/s

    EXECUTION
    iteration_duration.............: avg=113.26ms min=105.14ms med=111.76ms max=158.15ms p(90)=119.07ms p(95)=123.47ms
    iterations.....................: 1770   88.23798/s
    vus............................: 10     min=10        max=10
    vus_max........................: 10     min=10        max=10

    NETWORK
    data_received..................: 1.1 MB 57 kB/s
    data_sent......................: 1.2 MB 60 kB/s
```

## Discarded/failed run (honest)
- First k6 run returned 100% HTTP 401 because the shell token variable was not passed into the docker command (operator error). Result discarded; corrected run above is the reported measurement.

## Bottlenecks / observations
- All transfers used the same source/destination account pair, so DB row locks on the same balance rows serialize work (intentional correctness over parallelism).
- Single local Postgres container and single app instance; no tuning.
- Each request performs auth + idempotency + ledger posting + audit + notification + outbox enqueue in DB transaction.
- For higher throughput, spread load across many accounts, tune pool sizes, use partitioning/index review, and separate read/write paths. (Not implemented/measured here.)

## Partitioning study (design only, not applied)
- Candidates: `journal_lines` and `transactions`/`journal_entries` by month (RANGE on created_at/posted_at); keep `account_balances` unpartitioned (hot row per account).
- Would help: archival, large table scans, time-bounded reporting.
- Risks: cross-partition queries, FK/unique constraints complexity, migration/ops overhead.
- Decision: NOT applied. Current schema is small and correctness-first; revisit after measured volume.
