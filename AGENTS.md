# Project: UPI-style Payment & Ledger Engine (SIMULATED)

Read docs/implementation-plan.md before changing anything. Educational project: no real NPCI, UPI or bank integration. Never claim compliance or production readiness.

## Stack (only if the repo does not already use another; ask before changing an existing one)
Java 25, Spring Boot 4.1.x, Maven wrapper, PostgreSQL, Flyway, JUnit 5, Testcontainers. Redis and Kafka only in the phase that needs them. Check current official docs before using library APIs.

## Money rules (never break)
- Amounts are BIGINT paise (Java long). No float or double. Use Math.addExact / subtractExact.
- Every posted journal has debits == credits. Posted entries are never updated or deleted; correct with compensating entries.
- Journal, entries, balance projection, transaction, idempotency record and outbox event commit in ONE database transaction.
- Lock balance rows with SELECT ... FOR UPDATE in ascending account id order. Never check a balance in memory without the lock.
- No network or broker calls inside a database transaction.
- A timeout from the simulated network means UNKNOWN (PENDING), never FAILED.

## Workflow
- One phase at a time. Show the plan and file list, wait for approval, then implement.
- Tests with the code. Run `./mvnw verify` and show real output. Never weaken or skip a test to make it pass.
- No placeholders or fake implementations. Track each feature in docs/status.md as PLANNED, IMPLEMENTED, TESTED or SIMULATED.
- Never invent benchmark numbers or test results.
- After each verified step: small commit with a clear message, then push. Never force-push. Never commit secrets or .env.
- If a choice affects financial correctness or architecture, ask first. Record it in docs/adr/.
