-- Phase 3: users, roles, refresh tokens, accounts, VPAs.
-- Money-impacting balance tables come later; accounts here are identity/ownership records only.

CREATE TABLE ledger.users (
    id              UUID PRIMARY KEY,
    email           VARCHAR(320) NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    failed_logins   INT NOT NULL DEFAULT 0,
    locked_until    TIMESTAMPTZ NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    version         BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'LOCKED', 'DISABLED')),
    CONSTRAINT ck_users_failed_logins_nonneg CHECK (failed_logins >= 0)
);

CREATE UNIQUE INDEX ux_users_email_lower ON ledger.users (lower(email));
CREATE INDEX ix_users_status ON ledger.users (status);

CREATE TABLE ledger.roles (
    id          SMALLINT PRIMARY KEY,
    name        VARCHAR(50) NOT NULL UNIQUE,
    CONSTRAINT ck_roles_name CHECK (name IN ('ROLE_USER', 'ROLE_ADMIN'))
);

INSERT INTO ledger.roles (id, name) VALUES
    (1, 'ROLE_USER'),
    (2, 'ROLE_ADMIN');

CREATE TABLE ledger.user_roles (
    user_id     UUID NOT NULL REFERENCES ledger.users(id),
    role_id     SMALLINT NOT NULL REFERENCES ledger.roles(id),
    granted_at  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (user_id, role_id)
);

CREATE INDEX ix_user_roles_role_id ON ledger.user_roles (role_id);

CREATE TABLE ledger.refresh_tokens (
    id                  UUID PRIMARY KEY,
    user_id             UUID NOT NULL REFERENCES ledger.users(id),
    family_id           UUID NOT NULL,
    token_hash          VARCHAR(64) NOT NULL,
    issued_at           TIMESTAMPTZ NOT NULL,
    expires_at          TIMESTAMPTZ NOT NULL,
    revoked_at          TIMESTAMPTZ NULL,
    replaced_by_token_id UUID NULL REFERENCES ledger.refresh_tokens(id),
    reuse_detected_at   TIMESTAMPTZ NULL,
    CONSTRAINT ck_refresh_tokens_expiry CHECK (expires_at > issued_at)
);

CREATE UNIQUE INDEX ux_refresh_tokens_hash ON ledger.refresh_tokens (token_hash);
CREATE INDEX ix_refresh_tokens_user_id ON ledger.refresh_tokens (user_id);
CREATE INDEX ix_refresh_tokens_family_id ON ledger.refresh_tokens (family_id);
CREATE INDEX ix_refresh_tokens_expires_at ON ledger.refresh_tokens (expires_at);

CREATE TABLE ledger.accounts (
    id              UUID PRIMARY KEY,
    user_id         UUID NOT NULL REFERENCES ledger.users(id),
    account_type    VARCHAR(30) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    currency        CHAR(3) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    version         BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_accounts_type CHECK (account_type IN ('CUSTOMER', 'MERCHANT')),
    CONSTRAINT ck_accounts_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),
    CONSTRAINT ck_accounts_currency CHECK (currency = 'INR')
);

CREATE INDEX ix_accounts_user_id ON ledger.accounts (user_id);

CREATE TABLE ledger.vpas (
    id              UUID PRIMARY KEY,
    account_id      UUID NOT NULL REFERENCES ledger.accounts(id),
    handle          VARCHAR(100) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_vpas_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE UNIQUE INDEX ux_vpas_handle_lower ON ledger.vpas (lower(handle));
CREATE INDEX ix_vpas_account_id ON ledger.vpas (account_id);
