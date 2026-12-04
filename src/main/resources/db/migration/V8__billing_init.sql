-- =====================================================================
-- Module: billing   |   invoices, payments, allocations (design; not built in the submission)
-- The unique (provider, provider_event_id) index on billing_payment enforces duplicate-callback
-- protection at the database level.
-- =====================================================================
CREATE SEQUENCE billing_invoice_number_seq START 1;
CREATE SEQUENCE billing_payment_number_seq START 1;

CREATE TABLE billing_invoice (
    id              uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_number  varchar(24)   NOT NULL DEFAULT ('INV-' || lpad(nextval('billing_invoice_number_seq')::text, 8, '0')),
    customer_id     uuid          NOT NULL,
    branch_id       uuid          NOT NULL,
    service_id      uuid          NOT NULL,
    invoice_type    varchar(16)   NOT NULL DEFAULT 'INITIAL',
    status          varchar(16)   NOT NULL DEFAULT 'ISSUED',
    currency        char(3)       NOT NULL,
    total_amount    numeric(19,4) NOT NULL,   -- copied from the service's terms snapshot at generation; never recomputed from the plan
    paid_amount     numeric(19,4) NOT NULL DEFAULT 0,
    issued_at       timestamptz   NOT NULL DEFAULT now(),
    due_date        date,
    created_by      uuid          REFERENCES identity_user (id),
    created_at      timestamptz   NOT NULL DEFAULT now(),
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    version         bigint        NOT NULL DEFAULT 0,
    CONSTRAINT uq_invoice_number    UNIQUE (invoice_number),
    CONSTRAINT uq_invoice_id_branch UNIQUE (id, branch_id),
    CONSTRAINT fk_invoice_customer FOREIGN KEY (customer_id, branch_id) REFERENCES customer_customer (id, branch_id),
    CONSTRAINT fk_invoice_service  FOREIGN KEY (service_id, branch_id)  REFERENCES subscription_service (id, branch_id),
    CONSTRAINT ck_invoice_type     CHECK (invoice_type IN ('INITIAL', 'RECURRING')),
    CONSTRAINT ck_invoice_status   CHECK (status IN ('ISSUED', 'PARTIALLY_PAID', 'PAID', 'CANCELLED')),
    CONSTRAINT ck_invoice_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_invoice_total    CHECK (total_amount >= 0),
    CONSTRAINT ck_invoice_paid     CHECK (paid_amount >= 0 AND paid_amount <= total_amount),
    CONSTRAINT ck_invoice_paid_status CHECK (status <> 'PAID' OR paid_amount = total_amount)
);
-- Generating the initial invoice twice is impossible.
CREATE UNIQUE INDEX uq_invoice_initial_per_service ON billing_invoice (service_id)
    WHERE invoice_type = 'INITIAL' AND status <> 'CANCELLED';
CREATE INDEX ix_invoice_branch_status ON billing_invoice (branch_id, status, issued_at DESC);
CREATE INDEX ix_invoice_customer      ON billing_invoice (customer_id);

CREATE TABLE billing_payment (
    id                    uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_number        varchar(24)   NOT NULL DEFAULT ('PAY-' || lpad(nextval('billing_payment_number_seq')::text, 8, '0')),
    customer_id           uuid          NOT NULL,
    branch_id             uuid          NOT NULL,
    amount                numeric(19,4) NOT NULL,
    currency              char(3)       NOT NULL,
    method                varchar(16)   NOT NULL,
    channel               varchar(16)   NOT NULL DEFAULT 'MANUAL',
    provider              varchar(40),                       -- set only for provider-originated payments
    provider_event_id     varchar(120),
    provider_reference    varchar(120),
    status                varchar(20)   NOT NULL DEFAULT 'RECORDED',
    reference             varchar(100),
    received_at           timestamptz   NOT NULL,
    recorded_by           uuid          REFERENCES identity_user (id),
    created_at            timestamptz   NOT NULL DEFAULT now(),
    updated_at            timestamptz   NOT NULL DEFAULT now(),
    version               bigint        NOT NULL DEFAULT 0,
    CONSTRAINT uq_payment_number    UNIQUE (payment_number),
    CONSTRAINT uq_payment_id_branch UNIQUE (id, branch_id),
    CONSTRAINT fk_payment_customer FOREIGN KEY (customer_id, branch_id) REFERENCES customer_customer (id, branch_id),
    CONSTRAINT ck_payment_amount   CHECK (amount > 0),
    CONSTRAINT ck_payment_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_payment_method   CHECK (method IN ('CASH', 'BANK_TRANSFER', 'CARD', 'ONLINE')),
    CONSTRAINT ck_payment_channel  CHECK (channel IN ('MANUAL', 'PROVIDER')),
    CONSTRAINT ck_payment_status   CHECK (status IN ('RECORDED', 'PARTIALLY_ALLOCATED', 'ALLOCATED', 'REJECTED')),
    CONSTRAINT ck_payment_provider CHECK ((channel = 'PROVIDER') = (provider IS NOT NULL AND provider_event_id IS NOT NULL))
);
-- The same provider event can never create two payments.
CREATE UNIQUE INDEX uq_payment_provider_event ON billing_payment (provider, provider_event_id)
    WHERE provider_event_id IS NOT NULL;
CREATE INDEX ix_payment_branch_received ON billing_payment (branch_id, received_at DESC);
CREATE INDEX ix_payment_customer        ON billing_payment (customer_id);

CREATE TABLE billing_payment_allocation (
    id          uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id  uuid          NOT NULL,
    invoice_id  uuid          NOT NULL,
    branch_id   uuid          NOT NULL,
    amount      numeric(19,4) NOT NULL,
    created_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT fk_alloc_payment FOREIGN KEY (payment_id, branch_id) REFERENCES billing_payment (id, branch_id),
    CONSTRAINT fk_alloc_invoice FOREIGN KEY (invoice_id, branch_id) REFERENCES billing_invoice (id, branch_id),
    CONSTRAINT uq_alloc_payment_invoice UNIQUE (payment_id, invoice_id),
    CONSTRAINT ck_alloc_amount CHECK (amount > 0)
);
CREATE INDEX ix_alloc_invoice ON billing_payment_allocation (invoice_id);
