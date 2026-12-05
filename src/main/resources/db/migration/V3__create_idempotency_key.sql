CREATE TABLE idempotency_key (
    principal_type  VARCHAR(20)  NOT NULL,
    principal_id    BIGINT       NOT NULL,
    idem_key        VARCHAR(64)  NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    response_code   INT,
    response_body   TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    completed_at    TIMESTAMPTZ,

    CONSTRAINT pk_idempotency_key
        PRIMARY KEY (principal_type, principal_id, idem_key),
    CONSTRAINT ck_idem_principal_type
        CHECK (principal_type IN ('CUSTOMER', 'MERCHANT')),
    CONSTRAINT ck_idem_key_not_blank
        CHECK (idem_key <> ''),
    CONSTRAINT ck_idem_status
        CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    CONSTRAINT ck_idem_completed
        CHECK ((status = 'COMPLETED') = (response_code IS NOT NULL AND completed_at IS NOT NULL))
);

CREATE INDEX ix_idempotency_key_created_at ON idempotency_key (created_at);