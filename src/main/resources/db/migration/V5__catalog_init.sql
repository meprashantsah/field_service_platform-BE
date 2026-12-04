-- =====================================================================
-- Module: catalog   |   plans and immutable plan versions
-- A published plan version can never change; a price/benefit change = a new version.
-- =====================================================================
CREATE TABLE catalog_plan (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    code         varchar(40)  NOT NULL,
    name         varchar(150) NOT NULL,
    description  varchar(1000),
    status       varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    version      bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_plan_code   UNIQUE (code),
    CONSTRAINT ck_plan_status CHECK (status IN ('ACTIVE', 'RETIRED'))
);

CREATE TABLE catalog_plan_version (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    plan_id                 uuid          NOT NULL REFERENCES catalog_plan (id),
    version_number          integer       NOT NULL,
    status                  varchar(16)   NOT NULL DEFAULT 'DRAFT',
    price_amount            numeric(19,4) NOT NULL,
    currency                char(3)       NOT NULL,
    billing_period          varchar(16)   NOT NULL,
    contract_months         integer       NOT NULL DEFAULT 0,
    installation_required   boolean       NOT NULL DEFAULT true,   -- feeds the activation gate
    payment_required        boolean       NOT NULL DEFAULT true,   -- feeds the activation gate
    benefits                jsonb         NOT NULL DEFAULT '{}'::jsonb,
    effective_from          date,
    published_at            timestamptz,
    created_by              uuid          REFERENCES identity_user (id),
    created_at              timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uq_plan_version         UNIQUE (plan_id, version_number),
    CONSTRAINT ck_pv_status            CHECK (status IN ('DRAFT', 'PUBLISHED', 'RETIRED')),
    CONSTRAINT ck_pv_price             CHECK (price_amount >= 0),
    CONSTRAINT ck_pv_currency          CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_pv_period            CHECK (billing_period IN ('MONTHLY', 'QUARTERLY', 'YEARLY')),
    CONSTRAINT ck_pv_contract          CHECK (contract_months >= 0),
    CONSTRAINT ck_pv_published         CHECK (status = 'DRAFT' OR (effective_from IS NOT NULL AND published_at IS NOT NULL))
);
-- At most one draft per plan.
CREATE UNIQUE INDEX uq_plan_version_one_draft ON catalog_plan_version (plan_id) WHERE status = 'DRAFT';
CREATE INDEX ix_plan_version_plan_status ON catalog_plan_version (plan_id, status);

-- DB-level guard: once PUBLISHED, no commercial term may change; the only allowed move is PUBLISHED -> RETIRED.
CREATE FUNCTION catalog_plan_version_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.status <> 'DRAFT' THEN
            RAISE EXCEPTION 'plan version % is immutable once published and cannot be deleted', OLD.id
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF OLD.status <> 'DRAFT' THEN
        IF NEW.plan_id               IS DISTINCT FROM OLD.plan_id
        OR NEW.version_number        IS DISTINCT FROM OLD.version_number
        OR NEW.price_amount          IS DISTINCT FROM OLD.price_amount
        OR NEW.currency              IS DISTINCT FROM OLD.currency
        OR NEW.billing_period        IS DISTINCT FROM OLD.billing_period
        OR NEW.contract_months       IS DISTINCT FROM OLD.contract_months
        OR NEW.installation_required IS DISTINCT FROM OLD.installation_required
        OR NEW.payment_required      IS DISTINCT FROM OLD.payment_required
        OR NEW.benefits              IS DISTINCT FROM OLD.benefits
        OR NEW.effective_from        IS DISTINCT FROM OLD.effective_from
        OR NEW.published_at          IS DISTINCT FROM OLD.published_at THEN
            RAISE EXCEPTION 'plan version % is immutable once published', OLD.id
                USING ERRCODE = '23514';
        END IF;
        IF NEW.status IS DISTINCT FROM OLD.status
           AND NOT (OLD.status = 'PUBLISHED' AND NEW.status = 'RETIRED') THEN
            RAISE EXCEPTION 'illegal plan version status change % -> %', OLD.status, NEW.status
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_catalog_plan_version_guard
    BEFORE UPDATE OR DELETE ON catalog_plan_version
    FOR EACH ROW EXECUTE FUNCTION catalog_plan_version_guard();
