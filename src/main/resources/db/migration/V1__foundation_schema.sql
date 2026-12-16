-- Phase 2 foundation: schema and role boundaries only.
-- No business/payment/ledger tables yet.
-- Schema/roles are created by docker/postgres/init/01-create-roles.sh (local)
-- and by Testcontainers init script. This migration records the baseline and
-- ensures grants/default privileges are correct when run by the migrator role.

GRANT USAGE ON SCHEMA ledger TO ledger_app;

ALTER DEFAULT PRIVILEGES FOR ROLE ledger_migrator IN SCHEMA ledger
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ledger_app;
ALTER DEFAULT PRIVILEGES FOR ROLE ledger_migrator IN SCHEMA ledger
    GRANT USAGE, SELECT ON SEQUENCES TO ledger_app;
