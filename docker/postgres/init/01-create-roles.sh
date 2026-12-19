#!/usr/bin/env bash
set -euo pipefail

# Runs only on first database initialization (empty volume).
# Creates separate migration and runtime users. Passwords come from compose env.

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-SQL
  DO \$\$
  BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${LEDGER_MIGRATOR_USER}') THEN
      EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', '${LEDGER_MIGRATOR_USER}', '${LEDGER_MIGRATOR_PASSWORD}');
    END IF;
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${LEDGER_APP_USER}') THEN
      EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', '${LEDGER_APP_USER}', '${LEDGER_APP_PASSWORD}');
    END IF;
  END
  \$\$;

  GRANT CONNECT ON DATABASE ${POSTGRES_DB} TO ${LEDGER_MIGRATOR_USER};
  GRANT CONNECT ON DATABASE ${POSTGRES_DB} TO ${LEDGER_APP_USER};

  -- Allow migrator to create/own objects in public during bootstrap.
  GRANT USAGE, CREATE ON SCHEMA public TO ${LEDGER_MIGRATOR_USER};

  -- Dedicated application schema owned by migrator (Flyway history lives here).
  CREATE SCHEMA IF NOT EXISTS ledger AUTHORIZATION ${LEDGER_MIGRATOR_USER};
  GRANT USAGE ON SCHEMA ledger TO ${LEDGER_APP_USER};
  ALTER DEFAULT PRIVILEGES FOR ROLE ${LEDGER_MIGRATOR_USER} IN SCHEMA ledger
      GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${LEDGER_APP_USER};
  ALTER DEFAULT PRIVILEGES FOR ROLE ${LEDGER_MIGRATOR_USER} IN SCHEMA ledger
      GRANT USAGE, SELECT ON SEQUENCES TO ${LEDGER_APP_USER};

  -- V6__restrict_ledger_app_privileges.sql revokes UPDATE/DELETE on posted
  -- journal tables after Flyway creates them. Keep LEDGER_APP_USER=ledger_app
  -- (the default) so that migration targets the same runtime role.
SQL
