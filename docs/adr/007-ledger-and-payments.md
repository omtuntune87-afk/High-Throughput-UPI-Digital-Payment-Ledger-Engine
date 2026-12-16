# ADR 007 - Phase 4/5 ledger core and payments (SIMULATED)

- Status: Accepted
- Date: 2026-12-17

## Context
Phases 4-5 require a double-entry ledger and basic payment flows. All money movement is simulated (no real NPCI/UPI/bank).

## Decisions
- **Money type:** BIGINT paise (`long`) everywhere. No float/double. Arithmetic uses `Math.addExact`/`negateExact`.
- **Ledger model:** `ledger_accounts` + `account_balances` projection + immutable `journal_entries`/`journal_lines`. User wallets are CREDIT-normal (`balance = credits - debits`), no negative balances (`allow_negative=false`). System accounts (SYSTEM_CASH, SUSPENSE, MERCHANT_CLEARING) are DEBIT-normal and may go negative.
- **Integrity constraints:** DB trigger blocks UPDATE/DELETE on journal tables (immutability). Deferrable constraint trigger checks each journal is balanced (debits==credits), `entry_count` matches actual lines, and at least 2 lines. Balance trigger rejects negative balances when `allow_negative=false`.
- **Posting atomicity:** journal header + lines + balance projection updates commit in one DB transaction. No network/broker calls inside tx.
- **Locking:** affected `account_balances` rows are locked with `SELECT ... FOR UPDATE` in ascending `ledger_account_id` order before applying deltas. This prevents deadlocks and lost updates.
- **Insufficient funds:** detected under lock; throws `InsufficientFundsException` (no rollback of outer business tx) so payment service can commit a FAILED transaction + idempotency response. Journal is not partially written.
- **Idempotency:** `idempotency_records` unique `(user_id, idem_key)`. Insert uses `ON CONFLICT DO NOTHING` then locks/read existing row. Same key + different request hash => 409 conflict. Same key + completed => stored response returned. In-progress duplicate => 409.
- **Refunds:** partial refunds allowed up to original amount. Original transaction row is locked (`FOR UPDATE`) before refund; refunded amount incremented atomically; concurrent refunds cannot exceed original.
- **Payment requests:** simple PENDING/PAID/DECLINED state; accept performs transfer atomically; decline/idempotent re-accept handled by state checks.
- **Reconciliation:** SQL compares projected balance to sum of journal lines per account (normal-side aware). Test corrupts a balance row and verifies mismatch detection.

## Consequences
- Immutable journal cleanup is impossible by design; tests use unique data and only delete non-immutable rows.
- No outbox publisher/consumer yet (outbox table exists); added in Phase 6.
- No PENDING/timeout recovery yet; transfer/funding are synchronous simulated postings.
