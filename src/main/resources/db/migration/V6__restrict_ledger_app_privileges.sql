-- Production-style least privilege for the runtime role.
-- Posted journals and their lines are append-only: the application role may
-- INSERT/SELECT them but can never UPDATE or DELETE them. Compensation is done
-- with new journal entries, not by mutating posted rows.
REVOKE UPDATE, DELETE ON ledger.journal_entries, ledger.journal_lines FROM ledger_app;
GRANT SELECT, INSERT ON ledger.journal_entries, ledger.journal_lines TO ledger_app;
