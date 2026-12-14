# ADR 003: Payment Atomicity, Idempotency, and Concurrency Control

- **Status:** Accepted (Phase 1)
- **Date:** 2026-12-14
- **Deciders:** Project owner (via instructions) + implementation agent
- **Related:** `AGENTS.md`, `docs/implementation-plan.md`

## Context

The transfer workflow must be safe under retries, concurrency, and partial failures. The domain requires that a payment either applies correctly or does not apply at all, and duplicate client requests must not create duplicate money movement.

## Decision

### Atomicity boundary
For a local transfer (no simulated external network dependency inside the DB transaction), commit the following in **one PostgreSQL transaction**:

- transaction record/state transition
- idempotency record (key + request hash + stored response)
- ledger journal and ledger entries
- balance projection updates
- outbox event(s)

No network or broker calls occur inside this database transaction.

### Idempotency
- Require an `Idempotency-Key` for transfer/create-payment endpoints that mutate money.
- Store an idempotency record scoped by `(user_id, idem_key)` with a request hash.
- Behavior:
  - **New key:** process request and store the response atomically with the business result.
  - **Same key + same payload:** return the original stored response.
  - **Same key + different payload:** return a conflict (409).
- A business failure (e.g., insufficient funds) is a committed domain outcome with a stored FAILED response (no ledger posting for the failed transfer).
- An infrastructure failure rolls back the transaction so the same key can be retried safely.

### Concurrency control
- Use **pessimistic locking** with `SELECT ... FOR UPDATE` on balance rows.
- Lock rows in **ascending account id order** to avoid deadlocks.
- Check balances only after acquiring the required locks.
- Use `READ COMMITTED` isolation (PostgreSQL default) for the chosen approach.
- Set a lock timeout to avoid indefinite waits; concurrent duplicates may wait on unique constraints and then read the first committed result.

### State handling
- Follow the planned state machine (`INITIATED -> VALIDATING -> PROCESSING -> SUCCESS/FAILED/PENDING`, etc.).
- `PENDING` is used only for uncertain simulated external-network outcomes.

## Rationale

- **Single local transaction** gives strong atomicity without sagas.
- **Idempotency + request hash** prevents duplicate posting and payload-replay confusion.
- **Ordered row locks** are simple and predictable for hot-account contention compared to optimistic retries.
- **Committed business failures** make retries deterministic and auditable.

## Alternatives considered

| Option | Verdict | Reason |
|---|---|---|
| Pessimistic row lock (`SELECT ... FOR UPDATE`) | Chosen | Simple, predictable under contention |
| Optimistic version check | Rejected for now | Retry storms on hot accounts |
| Atomic conditional UPDATE only | Deferred | Good benchmark candidate later, but less explicit for multi-row ledger posting |
| SERIALIZABLE isolation | Rejected for now | Correct but requires retry handling for serialization failures |

## Consequences

### Positive
- Deterministic behavior for retries and duplicates.
- Deadlock risk reduced by canonical lock ordering.
- Clear acceptance test target (₹1000 balance, ₹800 and ₹700 parallel payments => exactly one succeeds).

### Negative / tradeoffs
- Row locks can reduce throughput on hot accounts.
- Requires careful timeout/lock management and observability.

## Follow-up actions

- Phase 4/5: implement idempotency table/constraint and request-hash comparison.
- Phase 4/5: implement transfer service with ordered balance locking.
- Phase 4/5: add concurrency integration tests (including the acceptance scenario) using Testcontainers.
- Phase 7: benchmark atomic conditional UPDATE against the chosen locking approach (no invented numbers).
