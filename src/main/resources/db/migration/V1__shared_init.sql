-- =====================================================================
-- Module: shared   |   Cross-cutting tables used by every module
-- =====================================================================

-- Idempotency store for retryable mutating requests (Idempotency-Key header).
-- The UNIQUE (scope, idempotency_key) constraint - not application code - is what
-- guarantees that two concurrent identical requests cannot both execute.
CREATE TABLE shared_idempotency_key (
    id               uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    scope            varchar(200) NOT NULL,      -- "<userId>:<METHOD>:<path template>"
    idempotency_key  varchar(100) NOT NULL,      -- client supplied (UUID)
    request_hash     char(64)     NOT NULL,      -- SHA-256 of canonicalised request body
    status           varchar(16)  NOT NULL,
    response_status  integer,
    response_body    jsonb,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    completed_at     timestamptz,
    expires_at       timestamptz  NOT NULL,
    CONSTRAINT uq_idem_scope_key  UNIQUE (scope, idempotency_key),
    CONSTRAINT ck_idem_status     CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    CONSTRAINT ck_idem_completed  CHECK (status <> 'COMPLETED'
                                         OR (response_status IS NOT NULL AND completed_at IS NOT NULL))
);

CREATE INDEX ix_idem_expires_at ON shared_idempotency_key (expires_at);   -- cleanup job
