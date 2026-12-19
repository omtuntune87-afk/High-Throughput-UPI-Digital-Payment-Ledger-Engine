-- Financial transaction records must not be deleted by the application role.
-- Status updates are performed by the application; DELETE is denied.
-- Cleanup in tests uses the superuser connection; production has no delete path.
REVOKE DELETE ON ledger.transactions FROM ledger_app;
GRANT SELECT, INSERT, UPDATE ON ledger.transactions TO ledger_app;
