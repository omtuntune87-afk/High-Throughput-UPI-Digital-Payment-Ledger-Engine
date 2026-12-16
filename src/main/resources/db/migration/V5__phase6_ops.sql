-- Phase 6: fraud, audit, notifications, processed events, settlement, outbox support

CREATE TABLE ledger.fraud_alerts (
    id              UUID PRIMARY KEY,
    transaction_id  UUID NULL REFERENCES ledger.transactions(id),
    user_id         UUID NULL REFERENCES ledger.users(id),
    score           INT NOT NULL,
    category        VARCHAR(30) NOT NULL,
    decision        VARCHAR(20) NOT NULL,
    reasons         JSONB NOT NULL,
    review_status   VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_fraud_decision CHECK (decision IN ('ALLOW','REVIEW','BLOCK')),
    CONSTRAINT ck_fraud_review_status CHECK (review_status IN ('OPEN','REVIEWED','DISMISSED'))
);
CREATE INDEX ix_fraud_alerts_txn ON ledger.fraud_alerts (transaction_id);
CREATE INDEX ix_fraud_alerts_review ON ledger.fraud_alerts (review_status);

CREATE TABLE ledger.audit_logs (
    id              UUID PRIMARY KEY,
    actor_user_id   UUID NULL,
    action          VARCHAR(100) NOT NULL,
    target_type     VARCHAR(50) NOT NULL,
    target_id       UUID NULL,
    correlation_id  VARCHAR(100) NULL,
    metadata        JSONB NULL,
    created_at      TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_audit_logs_created ON ledger.audit_logs (created_at);

CREATE TABLE ledger.notifications (
    id              UUID PRIMARY KEY,
    user_id         UUID NOT NULL REFERENCES ledger.users(id),
    event_id        UUID NOT NULL,
    channel         VARCHAR(20) NOT NULL,
    message         VARCHAR(500) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT ux_notifications_user_event UNIQUE (user_id, event_id)
);
CREATE INDEX ix_notifications_user ON ledger.notifications (user_id, created_at);

CREATE TABLE ledger.processed_events (
    consumer_name   VARCHAR(100) NOT NULL,
    event_id        UUID NOT NULL,
    processed_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (consumer_name, event_id)
);

CREATE TABLE ledger.settlement_batches (
    id              UUID PRIMARY KEY,
    business_date   DATE NOT NULL,
    type            VARCHAR(30) NOT NULL,
    total_debits    BIGINT NOT NULL,
    total_credits   BIGINT NOT NULL,
    status          VARCHAR(20) NOT NULL,
    details         JSONB NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT ux_settlement_day_type UNIQUE (business_date, type)
);
