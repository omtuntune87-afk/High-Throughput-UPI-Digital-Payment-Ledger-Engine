-- Test-only bootstrap mirroring docker/postgres/init/01-create-roles.sh
CREATE ROLE ledger_migrator LOGIN PASSWORD 'ledger_migrator';
CREATE ROLE ledger_app LOGIN PASSWORD 'ledger_app';

CREATE SCHEMA IF NOT EXISTS ledger AUTHORIZATION ledger_migrator;

GRANT USAGE ON SCHEMA ledger TO ledger_app;
GRANT CONNECT ON DATABASE ledger TO ledger_migrator;
GRANT CONNECT ON DATABASE ledger TO ledger_app;

GRANT USAGE, CREATE ON SCHEMA ledger TO ledger_migrator;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA ledger TO ledger_app;
GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA ledger TO ledger_app;

ALTER DEFAULT PRIVILEGES FOR ROLE ledger_migrator IN SCHEMA ledger
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ledger_app;
ALTER DEFAULT PRIVILEGES FOR ROLE ledger_migrator IN SCHEMA ledger
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO ledger_app;

-- V6__restrict_ledger_app_privileges.sql revokes UPDATE/DELETE on journal tables
-- after Flyway creates them, so tests run with the production least-privilege role.
