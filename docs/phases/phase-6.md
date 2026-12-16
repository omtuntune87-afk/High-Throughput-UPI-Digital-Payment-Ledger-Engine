# Phase 6 - Advanced (SIMULATED)

Status: IN PROGRESS (2026-12-17)

## Scope
- Simulated external network (timeout/success/failure), SUSPENSE account, PENDING recovery worker.
- Transactional outbox publisher (DB table already exists) + Kafka publisher/consumers with idempotency and DLQ.
- Fraud rules with score/category/reasons (ALLOW/REVIEW/BLOCK).
- Notifications, audit logs.
- Ledger integrity verification job, daily settlement simulation.
- Admin endpoints/dashboard, Prometheus metrics and Grafana.

## Conservative decisions
- Timeout from simulated network => PENDING (never FAILED). Recovery worker resolves by querying simulated network by reference.
- Fraud: hard-limit breach => BLOCK; soft rules => REVIEW/flag; otherwise ALLOW. Block prevents posting.
- Kafka: JSON events, idempotent consumers using `processed_events` table; failures go to DLQ topic.
- No real NPCI/bank; network is an in-process simulator with controllable outcomes.
