CREATE TABLE account (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_type    VARCHAR(20)  NOT NULL,
    system_code     VARCHAR(50),
    owner_id        BIGINT,
    currency        CHAR(3)      NOT NULL,
    posted_balance  BIGINT       NOT NULL DEFAULT 0,
    pending_debit   BIGINT       NOT NULL DEFAULT 0,
    status          VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_account_type
        CHECK (account_type IN ('CUSTOMER', 'MERCHANT', 'SYSTEM')),
    CONSTRAINT ck_account_status
        CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    CONSTRAINT ck_account_currency
        CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_account_pending_non_negative
        CHECK (pending_debit >= 0),
    CONSTRAINT ck_account_available_non_negative
        CHECK (account_type = 'SYSTEM' OR posted_balance - pending_debit >= 0),
    CONSTRAINT ck_account_owner
        CHECK (
            (account_type = 'SYSTEM' AND system_code IS NOT NULL AND owner_id IS NULL)
            OR
            (account_type <> 'SYSTEM' AND system_code IS NULL AND owner_id IS NOT NULL)
        ),
    CONSTRAINT uq_account_id_currency UNIQUE (id, currency)
);

CREATE UNIQUE INDEX uq_account_system_code
    ON account (system_code, currency)
    WHERE account_type = 'SYSTEM';

CREATE UNIQUE INDEX uq_account_owner
    ON account (account_type, owner_id, currency)
    WHERE account_type <> 'SYSTEM';