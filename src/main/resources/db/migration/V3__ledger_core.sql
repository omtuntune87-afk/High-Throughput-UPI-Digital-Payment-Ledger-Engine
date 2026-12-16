-- Phase 4: ledger core (double-entry, immutable, balanced)
-- Amounts are BIGINT paise. No balance column on user accounts.

CREATE TABLE ledger.ledger_accounts (
    id              UUID PRIMARY KEY,
    account_id      UUID NULL REFERENCES ledger.accounts(id),
    code            VARCHAR(64) NOT NULL,
    account_type    VARCHAR(30) NOT NULL,
    normal_side     VARCHAR(10) NOT NULL,
    currency        CHAR(3) NOT NULL DEFAULT 'INR',
    allow_negative  BOOLEAN NOT NULL DEFAULT FALSE,
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_ledger_accounts_type CHECK (account_type IN ('USER_WALLET','SYSTEM_CASH','SUSPENSE','MERCHANT_CLEARING')),
    CONSTRAINT ck_ledger_accounts_normal_side CHECK (normal_side IN ('DEBIT','CREDIT')),
    CONSTRAINT ck_ledger_accounts_status CHECK (status IN ('ACTIVE','DISABLED')),
    CONSTRAINT ck_ledger_accounts_currency CHECK (currency = 'INR'),
    CONSTRAINT ux_ledger_accounts_code UNIQUE (code),
    CONSTRAINT ux_ledger_accounts_account_id UNIQUE (account_id)
);

CREATE INDEX ix_ledger_accounts_account_id ON ledger.ledger_accounts (account_id);

CREATE TABLE ledger.account_balances (
    ledger_account_id UUID PRIMARY KEY REFERENCES ledger.ledger_accounts(id),
    balance           BIGINT NOT NULL DEFAULT 0,
    currency          CHAR(3) NOT NULL DEFAULT 'INR',
    version           BIGINT NOT NULL DEFAULT 0,
    updated_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_account_balances_currency CHECK (currency = 'INR')
);

-- balance non-negative for accounts that do not allow negative (enforced also by service lock)
CREATE TABLE ledger.journal_entries (
    id              UUID PRIMARY KEY,
    transaction_id  UUID NULL,
    purpose         VARCHAR(50) NOT NULL,
    currency        CHAR(3) NOT NULL DEFAULT 'INR',
    entry_count     INT NOT NULL,
    posted_at       TIMESTAMPTZ NOT NULL,
    metadata        JSONB NULL,
    CONSTRAINT ck_journal_entries_currency CHECK (currency = 'INR'),
    CONSTRAINT ck_journal_entries_entry_count CHECK (entry_count >= 2)
);

CREATE UNIQUE INDEX ux_journal_entries_txn_purpose ON ledger.journal_entries (transaction_id, purpose) WHERE transaction_id IS NOT NULL;
CREATE INDEX ix_journal_entries_posted_at ON ledger.journal_entries (posted_at);

CREATE TABLE ledger.journal_lines (
    id                  UUID PRIMARY KEY,
    journal_entry_id    UUID NOT NULL REFERENCES ledger.journal_entries(id),
    ledger_account_id   UUID NOT NULL REFERENCES ledger.ledger_accounts(id),
    direction           VARCHAR(10) NOT NULL,
    amount_paise        BIGINT NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_journal_lines_direction CHECK (direction IN ('DEBIT','CREDIT')),
    CONSTRAINT ck_journal_lines_amount_positive CHECK (amount_paise > 0)
);

CREATE INDEX ix_journal_lines_journal ON ledger.journal_lines (journal_entry_id);
CREATE INDEX ix_journal_lines_account ON ledger.journal_lines (ledger_account_id, id);

-- Outbox for Phase 6+ (created now so posting can be atomic later; publisher comes later)
CREATE TABLE ledger.outbox_events (
    id              UUID PRIMARY KEY,
    aggregate_type  VARCHAR(50) NOT NULL,
    aggregate_id    UUID NULL,
    event_type      VARCHAR(100) NOT NULL,
    payload         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    published_at    TIMESTAMPTZ NULL
);
CREATE INDEX ix_outbox_unpublished ON ledger.outbox_events (created_at) WHERE published_at IS NULL;

-- Immutability: posted journals/lines cannot be updated or deleted.
CREATE OR REPLACE FUNCTION ledger.prevent_ledger_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Ledger rows are immutable (%, %)', TG_TABLE_NAME, TG_OP;
END;
$$;

CREATE TRIGGER trg_journal_entries_immutable
BEFORE UPDATE OR DELETE ON ledger.journal_entries
FOR EACH ROW EXECUTE FUNCTION ledger.prevent_ledger_mutation();

CREATE TRIGGER trg_journal_lines_immutable
BEFORE UPDATE OR DELETE ON ledger.journal_lines
FOR EACH ROW EXECUTE FUNCTION ledger.prevent_ledger_mutation();

-- Balance constraint: disallow negative unless account allows it.
CREATE OR REPLACE FUNCTION ledger.enforce_balance_non_negative()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    v_allow_negative BOOLEAN;
BEGIN
    SELECT allow_negative INTO v_allow_negative
    FROM ledger.ledger_accounts
    WHERE id = NEW.ledger_account_id;

    IF v_allow_negative IS FALSE AND NEW.balance < 0 THEN
        RAISE EXCEPTION 'Insufficient funds for ledger_account_id=% balance=%', NEW.ledger_account_id, NEW.balance;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_account_balances_non_negative
BEFORE INSERT OR UPDATE ON ledger.account_balances
FOR EACH ROW EXECUTE FUNCTION ledger.enforce_balance_non_negative();

-- Balanced journal check: deferred to commit so lines can be inserted after header.
CREATE OR REPLACE FUNCTION ledger.check_journal_balanced()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    v_journal_id UUID;
    v_entry_count INT;
    v_actual_count INT;
    v_debits BIGINT;
    v_credits BIGINT;
BEGIN
    v_journal_id := COALESCE(NEW.journal_entry_id, OLD.journal_entry_id);

    SELECT entry_count INTO v_entry_count
    FROM ledger.journal_entries
    WHERE id = v_journal_id;

    IF v_entry_count IS NULL THEN
        RAISE EXCEPTION 'Journal entry % not found for balance check', v_journal_id;
    END IF;

    SELECT COUNT(*), COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount_paise ELSE 0 END), 0),
           COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount_paise ELSE 0 END), 0)
    INTO v_actual_count, v_debits, v_credits
    FROM ledger.journal_lines
    WHERE journal_entry_id = v_journal_id;

    IF v_actual_count <> v_entry_count THEN
        RAISE EXCEPTION 'Journal % entry_count mismatch: expected % actual %', v_journal_id, v_entry_count, v_actual_count;
    END IF;
    IF v_debits <> v_credits THEN
        RAISE EXCEPTION 'Journal % unbalanced: debits=% credits=%', v_journal_id, v_debits, v_credits;
    END IF;
    IF v_actual_count < 2 THEN
        RAISE EXCEPTION 'Journal % must have at least 2 lines', v_journal_id;
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_journal_lines_balanced
AFTER INSERT ON ledger.journal_lines
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION ledger.check_journal_balanced();

-- Seed system accounts (SIMULATED). Used for funding and suspense/clearing.
INSERT INTO ledger.ledger_accounts (id, account_id, code, account_type, normal_side, currency, allow_negative, status, created_at)
VALUES
    ('00000000-0000-0000-0000-000000000001', NULL, 'SYSTEM_CASH', 'SYSTEM_CASH', 'DEBIT', 'INR', TRUE, 'ACTIVE', now()),
    ('00000000-0000-0000-0000-000000000002', NULL, 'SUSPENSE', 'SUSPENSE', 'DEBIT', 'INR', TRUE, 'ACTIVE', now()),
    ('00000000-0000-0000-0000-000000000003', NULL, 'MERCHANT_CLEARING', 'MERCHANT_CLEARING', 'DEBIT', 'INR', TRUE, 'ACTIVE', now())
ON CONFLICT (id) DO NOTHING;

INSERT INTO ledger.account_balances (ledger_account_id, balance, currency, version, updated_at)
SELECT id, 0, 'INR', 0, now() FROM ledger.ledger_accounts
WHERE id IN ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-000000000003')
ON CONFLICT (ledger_account_id) DO NOTHING;
