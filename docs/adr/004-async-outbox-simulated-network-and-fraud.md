# ADR 004: Async Outbox, Simulated Network Outcomes, and Fraud Defaults

- **Status:** Accepted (Phase 1)
- **Date:** 2026-12-14
- **Deciders:** Project owner (via instructions) + implementation agent
- **Related:** `AGENTS.md`, `docs/implementation-plan.md`

## Context

The system includes async side effects (notifications/reporting/audit delivery) and a simulated external payment network. It must not lose events, must not make external calls inside DB transactions, and must handle uncertain outcomes safely. The repo is empty, so plan defaults apply.

## Decision

### Outbox and async delivery
- Use the **transactional outbox** pattern.
- Write outbox events in the same DB transaction as the business/ledger commit.
- A separate publisher process/thread publishes outbox events to Kafka (when Kafka is introduced in the relevant phase).
- Consumers must be idempotent (use `processed_events` / event IDs).
- Start with one publisher to preserve simple ordering assumptions initially.

### Simulated external network
- The "external network" is **simulated only**. No real NPCI/UPI/bank integration.
- For flows that depend on the simulated network:
  1. Persist a PENDING/uncertain state and suspense movement as needed in a DB transaction.
  2. Call the simulator **outside** any DB transaction.
  3. Apply settlement/release in a second DB transaction based on the confirmed outcome.
- **Timeout = UNKNOWN/PENDING**, never `FAILED`.
- A recovery worker queries the simulator by reference before finalizing timed-out operations.
- `EXPIRED` is allowed only after the network confirms the operation did not execute.

### Refunds and reversals
- **Refund:** new, merchant-initiated payment back to customer; partial refunds allowed up to original amount; requires merchant funds; does not mutate original posted entries.
- **Reversal:** admin correction that mirrors a whole posting once; not allowed after any refund; lock original transaction row first.

### Fraud / currency defaults (Phase 1 defaults)
- **Currency:** INR only.
- **Fraud action:** block hard-limit breaches; flag everything else for review (`ALLOW` / `REVIEW` / `BLOCK` model, with reasons recorded).
- Fraud evaluation happens in the payment flow before committing a successful transfer; decisions and reasons are auditable.

## Rationale

- **Outbox** prevents lost notifications/events when DB commit succeeds but broker publish fails.
- **No external calls in DB tx** avoids holding locks during network latency/failures.
- **PENDING on timeout** prevents false-negative failure recording and double-settlement risk.
- **Default fraud/refund rules** provide safe, explicit behavior until product-specific rules are added.

## Consequences

### Positive
- Clear failure semantics for uncertain outcomes.
- Event publication is compatible with atomic local commits.
- Defaults are documented, reducing ambiguity for later phases.

### Negative / tradeoffs
- More moving parts (outbox publisher, recovery worker, idempotent consumers).
- PENDING states require operational/reconciliation workflows.

## Follow-up actions

- Phase 4/5: model transaction states and refund/reversal constraints.
- Phase 6: implement outbox table/publisher, Kafka consumers, fraud rules, recovery worker, settlement/reconciliation jobs.
- Phase 6/7: add retry/dead-letter/recovery/chaos tests.
- If a future change affects these defaults (currency/fraud/refund semantics), record a new ADR before implementation.
