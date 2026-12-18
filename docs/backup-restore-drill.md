# Backup / Restore Drill (SIMULATED)

**Date:** 2026-12-18  
**Environment:** local Docker Postgres 16-alpine (`ledger-postgres`), schema managed by Flyway migrations.

## Commands
```bash
# backup (schema + data for ledger schema)
docker exec ledger-postgres pg_dump -U postgres -d ledger --schema=ledger --no-owner --no-privileges > /tmp/ledger_backup.sql

# restore to fresh DB
docker exec ledger-postgres psql -U postgres -c 'DROP DATABASE IF EXISTS ledger_restore;'
docker exec ledger-postgres psql -U postgres -c 'CREATE DATABASE ledger_restore;'
docker exec -i ledger-postgres psql -U postgres -d ledger_restore < /tmp/ledger_backup.sql
```

## Observed result (real run)
- Backup file size: `20811` lines (`/tmp/ledger_backup.sql`).
- Restore exit code: `0`.
- Restored table verification:
  - `fraud_alerts, idempotency_records, journal_entries, journal_lines, ledger_accounts, notifications, outbox_events, payment_requests, processed_events, refresh_tokens, refunds, roles, settlement_batches, transaction_status_history, transactions, user_roles, users, vpas` (22 rows listed by information_schema query).

## Notes / limits
- Drill validates dump/restore of schema+data works locally.
- No point-in-time recovery/WAL archiving configured (SIMULATED/local scope).
- Production-grade backup encryption/retention/monitoring is out of scope.
