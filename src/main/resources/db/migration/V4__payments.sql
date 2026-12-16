-- Phase 5: payments, idempotency, refunds, payment requests

CREATE TABLE ledger.idempotency_records (
    id              UUID PRIMARY KEY,
    user_id         UUID NOT NULL REFERENCES ledger.users(id),
    idem_key        VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64) NOT NULL,
    response_status INT NULL,
    response_body   JSONB NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    completed_at    TIMESTAMPTZ NULL,
    CONSTRAINT ux_idempotency_user_key UNIQUE (user_id, idem_key)
);

CREATE TABLE ledger.transactions (
    id                  UUID PRIMARY KEY,
    type                VARCHAR(30) NOT NULL,
    status              VARCHAR(30) NOT NULL,
    from_ledger_account UUID NULL REFERENCES ledger.ledger_accounts(id),
    to_ledger_account   UUID NULL REFERENCES ledger.ledger_accounts(id),
    amount_paise        BIGINT NOT NULL,
    currency            CHAR(3) NOT NULL DEFAULT 'INR',
    reference_id        VARCHAR(100) NULL,
    idempotency_id      UUID NULL REFERENCES ledger.idempotency_records(id),
    refunded_amount_paise BIGINT NOT NULL DEFAULT 0,
    failure_code        VARCHAR(50) NULL,
    failure_reason      VARCHAR(255) NULL,
    metadata            JSONB NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_tx_type CHECK (type IN ('TRANSFER','MERCHANT_PAYMENT','FUNDING','REFUND','REVERSAL')),
    CONSTRAINT ck_tx_status CHECK (status IN ('INITIATED','VALIDATING','PROCESSING','SUCCESS','FAILED','PENDING','EXPIRED','REFUNDED','REVERSED')),
    CONSTRAINT ck_tx_amount_positive CHECK (amount_paise > 0),
    CONSTRAINT ck_tx_refunded_range CHECK (refunded_amount_paise >= 0 AND refunded_amount_paise <= amount_paise),
    CONSTRAINT ck_tx_currency CHECK (currency = 'INR')
);

CREATE INDEX ix_transactions_from_created ON ledger.transactions (from_ledger_account, created_at);
CREATE INDEX ix_transactions_to_created ON ledger.transactions (to_ledger_account, created_at);
CREATE INDEX ix_transactions_status ON ledger.transactions (status);

CREATE TABLE ledger.transaction_status_history (
    id              UUID PRIMARY KEY,
    transaction_id  UUID NOT NULL REFERENCES ledger.transactions(id),
    from_status     VARCHAR(30) NULL,
    to_status       VARCHAR(30) NOT NULL,
    reason          VARCHAR(255) NULL,
    created_at      TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_tx_status_history_txn ON ledger.transaction_status_history (transaction_id, created_at);

CREATE TABLE ledger.payment_requests (
    id                  UUID PRIMARY KEY,
    requester_account_id UUID NOT NULL REFERENCES ledger.accounts(id),
    payer_account_id    UUID NOT NULL REFERENCES ledger.accounts(id),
    amount_paise        BIGINT NOT NULL,
    currency            CHAR(3) NOT NULL DEFAULT 'INR',
    status              VARCHAR(20) NOT NULL,
    note                VARCHAR(255) NULL,
    expires_at          TIMESTAMPTZ NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL,
    paid_transaction_id UUID NULL REFERENCES ledger.transactions(id),
    CONSTRAINT ck_pr_status CHECK (status IN ('PENDING','PAID','DECLINED','EXPIRED','CANCELLED')),
    CONSTRAINT ck_pr_amount_positive CHECK (amount_paise > 0),
    CONSTRAINT ck_pr_currency CHECK (currency = 'INR')
);
CREATE INDEX ix_payment_requests_payer_status ON ledger.payment_requests (payer_account_id, status);
CREATE INDEX ix_payment_requests_requester ON ledger.payment_requests (requester_account_id, created_at);

CREATE TABLE ledger.refunds (
    id                  UUID PRIMARY KEY,
    original_txn_id     UUID NOT NULL REFERENCES ledger.transactions(id),
    refund_txn_id       UUID NOT NULL REFERENCES ledger.transactions(id),
    amount_paise        BIGINT NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_refunds_amount_positive CHECK (amount_paise > 0),
    CONSTRAINT ux_refunds_refund_txn UNIQUE (refund_txn_id)
);
CREATE INDEX ix_refunds_original ON ledger.refunds (original_txn_id);
