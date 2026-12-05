CREATE TABLE transfer (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    group_id         UUID         NOT NULL,
    transfer_type    VARCHAR(20)  NOT NULL,
    from_account_id  BIGINT       NOT NULL,
    to_account_id    BIGINT       NOT NULL,
    amount           BIGINT       NOT NULL,
    currency         CHAR(3)      NOT NULL,
    reversal_of_id   BIGINT,
    external_ref     VARCHAR(100),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_transfer_type
        CHECK (transfer_type IN ('CHARGE', 'PAYMENT', 'P2P', 'WITHDRAWAL', 'FEE', 'REVERSAL')),
    CONSTRAINT ck_transfer_amount_positive
        CHECK (amount > 0),
    CONSTRAINT ck_transfer_distinct_accounts
        CHECK (from_account_id <> to_account_id),
    CONSTRAINT ck_transfer_reversal
        CHECK ((transfer_type = 'REVERSAL') = (reversal_of_id IS NOT NULL)),
    CONSTRAINT ck_transfer_external_ref_required
        CHECK (transfer_type NOT IN ('CHARGE', 'PAYMENT') OR external_ref IS NOT NULL),

    CONSTRAINT fk_transfer_from
        FOREIGN KEY (from_account_id, currency) REFERENCES account (id, currency),
    CONSTRAINT fk_transfer_to
        FOREIGN KEY (to_account_id, currency) REFERENCES account (id, currency),
    CONSTRAINT fk_transfer_reversal_of
        FOREIGN KEY (reversal_of_id) REFERENCES transfer (id)
);

CREATE UNIQUE INDEX uq_transfer_reversal_once
    ON transfer (reversal_of_id)
    WHERE reversal_of_id IS NOT NULL;

CREATE UNIQUE INDEX uq_transfer_payment_order
    ON transfer (to_account_id, external_ref)
    WHERE transfer_type = 'PAYMENT';

CREATE UNIQUE INDEX uq_transfer_charge_ref
    ON transfer (external_ref)
    WHERE transfer_type = 'CHARGE';

CREATE INDEX ix_transfer_from_created ON transfer (from_account_id, created_at);
CREATE INDEX ix_transfer_to_created   ON transfer (to_account_id, created_at);
CREATE INDEX ix_transfer_group        ON transfer (group_id);

CREATE FUNCTION forbid_transfer_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'transfer is append-only: % is not allowed', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_transfer_no_update_delete
    BEFORE UPDATE OR DELETE ON transfer
    FOR EACH ROW EXECUTE FUNCTION forbid_transfer_mutation();

CREATE TRIGGER trg_transfer_no_truncate
    BEFORE TRUNCATE ON transfer
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_transfer_mutation();