CREATE TABLE banking.users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE banking.accounts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES banking.users(id),

    opening_balance_cents BIGINT NOT NULL
        CHECK (opening_balance_cents >= 0),

    balance_cents BIGINT NOT NULL
        CHECK (balance_cents >= 0),

    currency VARCHAR(3) NOT NULL DEFAULT 'EUR'
        CHECK (currency = 'EUR'),

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE banking.transfers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    requested_by UUID NOT NULL REFERENCES banking.users(id),

    source_account_id UUID NOT NULL
        REFERENCES banking.accounts(id),

    target_account_id UUID NOT NULL
        REFERENCES banking.accounts(id),

    amount_cents BIGINT NOT NULL
        CHECK (amount_cents > 0),

    idempotency_key VARCHAR(128) NOT NULL,

    status VARCHAR(16) NOT NULL
        CHECK (status IN ('PENDING', 'COMPLETED', 'DECLINED')),

    risk_score NUMERIC(6, 5)
        CHECK (risk_score BETWEEN 0 AND 1),

    decline_reason TEXT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT different_accounts
        CHECK (source_account_id <> target_account_id),

    CONSTRAINT unique_idempotency_key
        UNIQUE (requested_by, idempotency_key)
);

CREATE TABLE banking.ledger_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    transfer_id UUID NOT NULL
        REFERENCES banking.transfers(id),

    account_id UUID NOT NULL
        REFERENCES banking.accounts(id),

    amount_cents BIGINT NOT NULL
        CHECK (amount_cents <> 0),

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT unique_transfer_account_entry
        UNIQUE (transfer_id, account_id)
);

CREATE INDEX idx_accounts_user
    ON banking.accounts(user_id);

CREATE INDEX idx_transfers_source
    ON banking.transfers(source_account_id, created_at DESC);

CREATE INDEX idx_transfers_target
    ON banking.transfers(target_account_id, created_at DESC);

CREATE INDEX idx_ledger_account
    ON banking.ledger_entries(account_id, created_at DESC);