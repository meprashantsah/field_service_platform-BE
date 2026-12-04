-- =====================================================================
-- Module: customer   |   customers and their (multiple) service addresses
-- Branch ownership is immutable and propagated to children via composite FKs, so a child row can
-- never carry a branch_id different from its parent (a DB-level guard for cross-branch leakage).
-- =====================================================================
CREATE SEQUENCE customer_number_seq START 1;

CREATE TABLE customer_customer (
    id               uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_number  varchar(20)  NOT NULL DEFAULT ('CUS-' || lpad(nextval('customer_number_seq')::text, 8, '0')),
    branch_id        uuid         NOT NULL REFERENCES branch_branch (id),
    type             varchar(16)  NOT NULL DEFAULT 'INDIVIDUAL',
    full_name        varchar(200) NOT NULL,
    email            varchar(254),
    phone            varchar(32)  NOT NULL,
    status           varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    created_by       uuid         REFERENCES identity_user (id),
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    version          bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_customer_number    UNIQUE (customer_number),
    CONSTRAINT uq_customer_id_branch UNIQUE (id, branch_id),          -- target of composite FKs
    CONSTRAINT ck_customer_type      CHECK (type IN ('INDIVIDUAL', 'BUSINESS')),
    CONSTRAINT ck_customer_status    CHECK (status IN ('ACTIVE', 'INACTIVE', 'BLOCKED'))
);
-- Interim rule (open question): one phone number per customer within a branch.
CREATE UNIQUE INDEX uq_customer_branch_phone ON customer_customer (branch_id, phone);
CREATE INDEX ix_customer_branch_status_created ON customer_customer (branch_id, status, created_at DESC);
CREATE INDEX ix_customer_branch_name  ON customer_customer (branch_id, lower(full_name) text_pattern_ops);
CREATE INDEX ix_customer_branch_email ON customer_customer (branch_id, lower(email));

CREATE TABLE customer_service_address (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id  uuid         NOT NULL,
    branch_id    uuid         NOT NULL,
    label        varchar(60)  NOT NULL,                -- "Home", "Shop 2" ...
    line1        varchar(200) NOT NULL,
    line2        varchar(200),
    city         varchar(100) NOT NULL,
    state        varchar(100),
    postal_code  varchar(20)  NOT NULL,
    country      char(2)      NOT NULL DEFAULT 'IN',
    latitude     numeric(9,6),
    longitude    numeric(9,6),
    access_notes varchar(500),
    status       varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    version      bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_address_customer FOREIGN KEY (customer_id, branch_id)
        REFERENCES customer_customer (id, branch_id),
    CONSTRAINT uq_address_id_customer UNIQUE (id, customer_id),      -- target of services' composite FK
    CONSTRAINT ck_address_status  CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT ck_address_lat     CHECK (latitude  IS NULL OR latitude  BETWEEN -90  AND 90),
    CONSTRAINT ck_address_lon     CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
    CONSTRAINT ck_address_country CHECK (country ~ '^[A-Z]{2}$')
);
CREATE INDEX ix_address_customer ON customer_service_address (customer_id);
CREATE INDEX ix_address_branch   ON customer_service_address (branch_id);
