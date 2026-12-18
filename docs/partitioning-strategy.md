# Partitioning Strategy (Not Applied)

## Candidates
- `ledger.journal_lines` RANGE partition by month on `created_at`.
- `ledger.journal_entries` RANGE partition by month on `posted_at`.
- `ledger.transactions` RANGE partition by month on `created_at`.

## Why not applied
- Current volume is small (local/simulated). Correctness and constraints are priority.
- PostgreSQL partitioning requires unique constraints to include partition key; current unique keys (e.g., idempotency, outbox/event ids) would need redesign.
- Cross-partition queries/indexes add operational complexity.

## When to apply
- After measured volume shows large table scans/maintenance pain.
- Migrate with care: include partition key in uniqueness where required, update indexes, and validate reconciliation before/after.
