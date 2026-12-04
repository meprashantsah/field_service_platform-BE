-- =====================================================================
-- Module: branch
-- =====================================================================
CREATE TABLE branch_branch (
    id          uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    code        varchar(32)  NOT NULL,
    name        varchar(150) NOT NULL,
    city        varchar(100),
    status      varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    version     bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_branch_code   UNIQUE (code),
    CONSTRAINT ck_branch_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);
