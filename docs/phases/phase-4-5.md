# Phase 4-5 - Ledger Core + Payments (SIMULATED)

Status: IN PROGRESS (2026-12-17)

## Scope
- Ledger-first: ledger accounts, balance projection, journals, journal lines, DB triggers for balanced/immutable journals, entry_count check, balance CHECK constraint.
- Payments: transfers, merchant payments, payment requests, idempotency, row locking in ascending account id order, refunds, reversals.
- Simulated network/pending only as needed for state model hooks (full timeout/PENDING recovery in Phase 6).

## Conservative decisions
- INR only. Amounts are BIGINT paise (`long`), no float/double.
- Ledger accounts are credit-normal for wallet-like user accounts (`balance = credits - debits`) with `allow_negative=false`. System/funding/suspense accounts can be configured per-account.
- Journal posting is atomic in one DB transaction with idempotency record + transaction row + journal + lines + balance projection + outbox row (outbox table added now; publisher later).
- Balance updates use `SELECT ... FOR UPDATE` on `account_balances` rows in ascending `ledger_account_id` order. No in-memory balance check without lock.
- Timeout/unknown from simulated network means PENDING (Phase 6 will finalize). No network/broker calls inside DB tx.
- Refunds are partial-allowed up to original amount; concurrent refunds cannot exceed original.
- Payment request pay/decline is idempotent by state checks.

## Files (planned)
- `V3__ledger_core.sql`, `V4__payments.sql` (or combined as needed)
- ledger domain/repo/service (posting, balance lock, reconciliation)
- payment domain/repo/service/controllers
- idempotency service/filter/interceptor style
- tests: ledger invariants, overspend race, duplicate concurrent requests, concurrent refunds, property tests (jqwik), reconciliation detects corruption

## Done when
- Required tests pass, `./mvnw verify` green, CI green, docs/status updated.
