-- =====================================================================
-- Module: subscription   |   a customer's service at an address, terms snapshot, terms changes, overrides
-- Each service is an independent row: changing/cancelling one never touches another (rule R1).
-- =====================================================================
CREATE SEQUENCE subscription_service_number_seq START 1;

CREATE TABLE subscription_service (
    id                           uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    service_number               varchar(20)   NOT NULL DEFAULT ('SVC-' || lpad(nextval('subscription_service_number_seq')::text, 8, '0')),
    customer_id                  uuid          NOT NULL,
    branch_id                    uuid          NOT NULL,
    address_id                   uuid          NOT NULL,
    plan_id                      uuid          NOT NULL REFERENCES catalog_plan (id),
    plan_version_id              uuid          NOT NULL REFERENCES catalog_plan_version (id),
    status                       varchar(16)   NOT NULL DEFAULT 'PENDING',

    -- Terms snapshot taken at purchase (rule R6). Later plan changes never rewrite these columns;
    -- they only change through a recorded row in subscription_terms_change.
    terms_price_amount           numeric(19,4) NOT NULL,
    terms_currency               char(3)       NOT NULL,
    terms_billing_period         varchar(16)   NOT NULL,
    terms_contract_months        integer       NOT NULL,
    terms_installation_required  boolean       NOT NULL,
    terms_payment_required       boolean       NOT NULL,
    terms_benefits               jsonb         NOT NULL DEFAULT '{}'::jsonb,

    activated_at                 timestamptz,
    cancelled_at                 timestamptz,
    cancel_reason                varchar(500),
    created_by                   uuid          REFERENCES identity_user (id),
    created_at                   timestamptz   NOT NULL DEFAULT now(),
    updated_at                   timestamptz   NOT NULL DEFAULT now(),
    version                      bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_service_number      UNIQUE (service_number),
    CONSTRAINT uq_service_id_branch   UNIQUE (id, branch_id),
    CONSTRAINT uq_service_id_customer UNIQUE (id, customer_id),
    CONSTRAINT fk_service_customer FOREIGN KEY (customer_id, branch_id) REFERENCES customer_customer (id, branch_id),
    CONSTRAINT fk_service_address  FOREIGN KEY (address_id, customer_id) REFERENCES customer_service_address (id, customer_id),
    CONSTRAINT ck_service_status    CHECK (status IN ('PENDING', 'ACTIVE', 'SUSPENDED', 'CANCELLED')),
    CONSTRAINT ck_service_price     CHECK (terms_price_amount >= 0),
    CONSTRAINT ck_service_currency  CHECK (terms_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_service_period    CHECK (terms_billing_period IN ('MONTHLY', 'QUARTERLY', 'YEARLY')),
    CONSTRAINT ck_service_contract  CHECK (terms_contract_months >= 0),
    -- State/column consistency: a service cannot be ACTIVE (or SUSPENDED) without ever having been activated.
    CONSTRAINT ck_service_activated CHECK (status NOT IN ('ACTIVE', 'SUSPENDED') OR activated_at IS NOT NULL),
    CONSTRAINT ck_service_cancelled CHECK (status <> 'CANCELLED' OR cancelled_at IS NOT NULL)
);
CREATE INDEX ix_service_customer        ON subscription_service (customer_id);
CREATE INDEX ix_service_address         ON subscription_service (address_id);
CREATE INDEX ix_service_plan_version    ON subscription_service (plan_version_id);
CREATE INDEX ix_service_branch_status   ON subscription_service (branch_id, status, created_at DESC);
-- One PENDING or ACTIVE service per customer, address and plan. A SUSPENDED or CANCELLED one does not
-- count, so the plan can be sold again to the same person at the same address.
CREATE UNIQUE INDEX uq_service_one_live_per_plan_address
    ON subscription_service (customer_id, address_id, plan_id)
    WHERE status IN ('PENDING', 'ACTIVE');

-- Explicit, audited change of an existing service's terms (rule R6). Without a row here, terms cannot move.
CREATE TABLE subscription_terms_change (
    id                  uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    service_id          uuid         NOT NULL,
    branch_id           uuid         NOT NULL,
    from_plan_version_id uuid        NOT NULL REFERENCES catalog_plan_version (id),
    to_plan_version_id   uuid        NOT NULL REFERENCES catalog_plan_version (id),
    old_terms           jsonb        NOT NULL,
    new_terms           jsonb        NOT NULL,
    reason              varchar(500) NOT NULL,
    effective_date      date         NOT NULL,
    status              varchar(16)  NOT NULL DEFAULT 'REQUESTED',
    requested_by        uuid         NOT NULL REFERENCES identity_user (id),
    approved_by         uuid         REFERENCES identity_user (id),
    decided_at          timestamptz,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    version             bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_terms_change_service FOREIGN KEY (service_id, branch_id) REFERENCES subscription_service (id, branch_id),
    CONSTRAINT ck_terms_change_status  CHECK (status IN ('REQUESTED', 'APPROVED', 'APPLIED', 'REJECTED')),
    CONSTRAINT ck_terms_change_versions CHECK (from_plan_version_id <> to_plan_version_id),
    CONSTRAINT ck_terms_change_approver CHECK (approved_by IS NULL OR approved_by <> requested_by),
    CONSTRAINT ck_terms_change_decided  CHECK (status = 'REQUESTED' OR (approved_by IS NOT NULL AND decided_at IS NOT NULL))
);
CREATE INDEX ix_terms_change_service ON subscription_terms_change (service_id, created_at DESC);

-- Explicitly approved override of one activation check (rule R4). Never a flag on the service.
CREATE TABLE subscription_activation_override (
    id             uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    service_id     uuid         NOT NULL,
    branch_id      uuid         NOT NULL,
    check_code     varchar(24)  NOT NULL,
    reason         varchar(500) NOT NULL,
    status         varchar(16)  NOT NULL DEFAULT 'REQUESTED',
    requested_by   uuid         NOT NULL REFERENCES identity_user (id),
    approved_by    uuid         REFERENCES identity_user (id),
    decided_at     timestamptz,
    expires_at     timestamptz  NOT NULL,
    consumed_at    timestamptz,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    version        bigint       NOT NULL DEFAULT 0,
    CONSTRAINT fk_override_service  FOREIGN KEY (service_id, branch_id) REFERENCES subscription_service (id, branch_id),
    CONSTRAINT ck_override_check    CHECK (check_code IN ('INSTALLATION', 'PAYMENT')),
    CONSTRAINT ck_override_status   CHECK (status IN ('REQUESTED', 'APPROVED', 'REJECTED', 'EXPIRED', 'CONSUMED')),
    -- Four-eyes rule: the approver can never be the requester.
    CONSTRAINT ck_override_approver CHECK (approved_by IS NULL OR approved_by <> requested_by),
    CONSTRAINT ck_override_decided  CHECK (status IN ('REQUESTED', 'EXPIRED')
                                           OR (approved_by IS NOT NULL AND decided_at IS NOT NULL)),
    CONSTRAINT ck_override_consumed CHECK (status <> 'CONSUMED' OR consumed_at IS NOT NULL)
);
-- At most one open override per service and check.
CREATE UNIQUE INDEX uq_override_one_open ON subscription_activation_override (service_id, check_code)
    WHERE status IN ('REQUESTED', 'APPROVED');
CREATE INDEX ix_override_service ON subscription_activation_override (service_id);
