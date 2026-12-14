# ADR 002: Ledger Model and Money Invariants

- **Status:** Accepted (Phase 1)
- **Date:** 2026-12-14
- **Deciders:** Project owner (via instructions) + implementation agent
- **Related:** `AGENTS.md`, `docs/implementation-plan.md`

## Context

The system handles money-like values and must be auditable and correct. The project is simulated (no real bank/NPCI/UPI integration) but must still model financial correctness rigorously. The implementation plan defines a double-entry ledger with journals, entries, and balance projections.

## Decision

### Money representation
- Store monetary amounts as **BIGINT paise** (`long` in Java).
- **Never** use `float` or `double` for money.
- Use `Math.addExact` / `Math.subtractExact` (and equivalent safe arithmetic) for money calculations.

### Ledger model
- Use a double-entry ledger:
  - `ledger_transactions` (journal) represent a posted business posting.
  - `ledger_entries` are the immutable debit/credit lines.
  - `account_balances` is a derived projection for fast reads.
- Customer wallets are **credit-normal**: `balance = credits - debits`.
- Funding money is represented as a journal against a **SYSTEM** ledger account (no money created from nowhere).

### Invariants (must hold)
- Every posted journal has `debits == credits`.
- Every posted journal has at least two entries and `entry_count` matches actual entries.
- Posted ledger entries/journals are **never updated or deleted**.
- Corrections are made with **compensating entries** (new journals), not mutation.
- No overdraft unless an account explicitly allows negative balance (default disallow).
- Balance projection must equal the sum of ledger entries (verified by reconciliation).

### Enforcement strategy
- Application-level checks in the ledger service (only writer of journals/entries/balances).
- Database constraints/triggers where appropriate (e.g., deferred check for balanced journal / entry count, immutability trigger, non-negative balance check).
- Reconciliation/integrity job to detect projection drift.

## Rationale

- **Integer paise** avoids floating-point rounding errors.
- **Double-entry** provides an auditable accounting trail and supports reconciliation.
- **Immutability** preserves history and prevents silent money corruption.
- **Derived balance projection** gives performance but remains safe because it is updated in the same transaction and rechecked.

## Consequences

### Positive
- Strong auditability and explainability for money movement.
- Clear correctness properties for tests (property/concurrency/reconciliation tests).

### Negative / tradeoffs
- More schema and logic complexity than a single mutable balance column.
- Requires careful transaction design and DB constraints.

## Follow-up actions

- Phase 4/5: implement schema/migrations for ledger tables and constraints.
- Phase 4/5: implement ledger service as the only writer path.
- Phase 6/7: add reconciliation/integrity checks and property tests.
- Record any deviation affecting financial correctness as a new ADR before implementation.
