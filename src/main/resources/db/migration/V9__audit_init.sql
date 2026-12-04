-- =====================================================================
-- Module: audit   |   append-only audit trail
-- No foreign keys on purpose: an audit row must survive (and never block) changes to what it describes.
-- =====================================================================
CREATE TABLE audit_record (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    occurred_at  timestamptz  NOT NULL DEFAULT now(),
    actor_id     uuid,                                -- null for system/provider actors
    actor_role   varchar(40),
    branch_id    uuid,                                -- null for non-branch events (e.g. login)
    action       varchar(80)  NOT NULL,               -- e.g. 'installation.completion.conflict'
    entity_type  varchar(60)  NOT NULL,
    entity_id    uuid,
    outcome      varchar(16)  NOT NULL DEFAULT 'SUCCESS',
    summary      jsonb,                               -- before/after summary; never secrets or raw PII
    trace_id     varchar(64),
    ip_address   varchar(45),
    user_agent   varchar(255),
    CONSTRAINT ck_audit_outcome CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILURE'))
);
CREATE INDEX ix_audit_entity ON audit_record (entity_type, entity_id, occurred_at DESC);
CREATE INDEX ix_audit_branch ON audit_record (branch_id, occurred_at DESC);
CREATE INDEX ix_audit_actor  ON audit_record (actor_id, occurred_at DESC);

-- Append-only: UPDATE, DELETE and TRUNCATE are rejected at the database level.
CREATE FUNCTION audit_record_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_record is append-only (% not allowed)', TG_OP USING ERRCODE = '23514';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_audit_record_no_update_delete
    BEFORE UPDATE OR DELETE ON audit_record
    FOR EACH ROW EXECUTE FUNCTION audit_record_immutable();

CREATE TRIGGER trg_audit_record_no_truncate
    BEFORE TRUNCATE ON audit_record
    FOR EACH STATEMENT EXECUTE FUNCTION audit_record_immutable();
