-- =====================================================================
-- Module: identity   |   users, roles, permissions, branch grants, refresh tokens
-- Cross-module FK (documented exception): identity_user_branch_grant -> branch_branch
-- =====================================================================
CREATE TABLE identity_user (
    id                  uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    email               varchar(254) NOT NULL,
    password_hash       varchar(255) NOT NULL,        -- Argon2id / bcrypt; never returned by any API
    full_name           varchar(150) NOT NULL,
    phone               varchar(32),
    status              varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    failed_login_count  integer      NOT NULL DEFAULT 0,
    locked_until        timestamptz,
    last_login_at       timestamptz,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    version             bigint       NOT NULL DEFAULT 0,
    CONSTRAINT ck_user_status   CHECK (status IN ('ACTIVE', 'LOCKED', 'DISABLED')),
    CONSTRAINT ck_user_failed   CHECK (failed_login_count >= 0)
);
CREATE UNIQUE INDEX uq_identity_user_email ON identity_user (lower(email));

CREATE TABLE identity_role (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    code         varchar(40)  NOT NULL,
    name         varchar(100) NOT NULL,
    description  varchar(300),
    CONSTRAINT uq_role_code UNIQUE (code)
);

CREATE TABLE identity_permission (
    code         varchar(80)  PRIMARY KEY,           -- e.g. 'installation:complete'
    description  varchar(300) NOT NULL
);

CREATE TABLE identity_role_permission (
    role_id          uuid        NOT NULL REFERENCES identity_role (id),
    permission_code  varchar(80) NOT NULL REFERENCES identity_permission (code),
    PRIMARY KEY (role_id, permission_code)
);

-- A user holds a role *in a branch*. Branch-level access is derived exclusively from this table.
CREATE TABLE identity_user_branch_grant (
    id          uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid        NOT NULL REFERENCES identity_user (id),
    branch_id   uuid        NOT NULL REFERENCES branch_branch (id),
    role_id     uuid        NOT NULL REFERENCES identity_role (id),
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  uuid        REFERENCES identity_user (id),
    CONSTRAINT uq_grant UNIQUE (user_id, branch_id, role_id)
);
CREATE INDEX ix_grant_user   ON identity_user_branch_grant (user_id);
CREATE INDEX ix_grant_branch ON identity_user_branch_grant (branch_id);

-- Refresh tokens are stored hashed and rotated on every use; a reused (revoked) token revokes the whole family.
CREATE TABLE identity_refresh_token (
    id            uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       uuid        NOT NULL REFERENCES identity_user (id),
    token_hash    char(64)    NOT NULL,
    family_id     uuid        NOT NULL,
    expires_at    timestamptz NOT NULL,
    revoked_at    timestamptz,
    replaced_by   uuid,
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_refresh_token_hash UNIQUE (token_hash)
);
CREATE INDEX ix_refresh_user   ON identity_refresh_token (user_id);
CREATE INDEX ix_refresh_family ON identity_refresh_token (family_id);

-- ---------------------------------------------------------------------
-- Reference data: roles, permissions and the initial permission matrix (Q9 interim)
-- ---------------------------------------------------------------------
INSERT INTO identity_permission (code, description) VALUES
 ('branch:manage',                  'Create and edit branches'),
 ('user:manage',                    'Create users and manage role/branch grants'),
 ('plan:read',                      'View plans and plan versions'),
 ('plan:manage',                    'Create plans and publish plan versions'),
 ('customer:read',                  'View customers and addresses'),
 ('customer:create',                'Register customers'),
 ('customer:update',                'Edit customers and addresses'),
 ('service:read',                   'View customer services'),
 ('service:create',                 'Create a service for a customer'),
 ('service:update',                 'Suspend/resume a service'),
 ('service:cancel',                 'Cancel a service'),
 ('service:terms-change:request',   'Request a terms change on an existing service'),
 ('service:terms-change:approve',   'Approve a terms change'),
 ('activation:request',             'Attempt to activate a service'),
 ('activation:override:request',    'Request an activation override'),
 ('activation:override:approve',    'Approve or reject an activation override'),
 ('installation:read',              'View all installation jobs in granted branches'),
 ('installation:manage',            'Create, assign, reschedule and cancel installation jobs'),
 ('installation:read-assigned',     'View installation jobs assigned to me'),
 ('installation:complete',          'Complete/sync an installation job assigned to me'),
 ('installation:review',            'Resolve installation submissions that need review'),
 ('invoice:read',                   'View invoices'),
 ('invoice:create',                 'Generate invoices'),
 ('payment:read',                   'View payments'),
 ('payment:record',                 'Record and allocate payments'),
 ('audit:read',                     'View audit records');

INSERT INTO identity_role (code, name, description) VALUES
 ('ADMIN',          'Administrator',     'Manages branches, users and plans; no customer data access unless also granted a branch role'),
 ('BRANCH_MANAGER', 'Branch manager',    'Full operational access within granted branches, incl. approvals and reviews'),
 ('OFFICE_STAFF',   'Office staff',      'Day-to-day operations within granted branches'),
 ('FIELD_ENGINEER', 'Field engineer',    'Sees and completes only jobs assigned to them'),
 ('CUSTOMER',       'Customer',          'Reserved for future self-service; holds no permissions today');

INSERT INTO identity_role_permission (role_id, permission_code)
SELECT r.id, p FROM identity_role r, unnest(ARRAY[
  'branch:manage','user:manage','plan:read','plan:manage','audit:read'
]) AS p WHERE r.code = 'ADMIN';

INSERT INTO identity_role_permission (role_id, permission_code)
SELECT r.id, p FROM identity_role r, unnest(ARRAY[
  'plan:read','customer:read','customer:create','customer:update',
  'service:read','service:create','service:update','service:cancel',
  'service:terms-change:request','service:terms-change:approve',
  'activation:request','activation:override:request','activation:override:approve',
  'installation:read','installation:manage','installation:review',
  'invoice:read','invoice:create','payment:read','payment:record',
  'audit:read'
]) AS p WHERE r.code = 'BRANCH_MANAGER';

INSERT INTO identity_role_permission (role_id, permission_code)
SELECT r.id, p FROM identity_role r, unnest(ARRAY[
  'plan:read','customer:read','customer:create','customer:update',
  'service:read','service:create','service:update',
  'service:terms-change:request','activation:request','activation:override:request',
  'installation:read','installation:manage',
  'invoice:read','invoice:create','payment:read','payment:record'
]) AS p WHERE r.code = 'OFFICE_STAFF';

INSERT INTO identity_role_permission (role_id, permission_code)
SELECT r.id, p FROM identity_role r, unnest(ARRAY[
  'installation:read-assigned','installation:complete'
]) AS p WHERE r.code = 'FIELD_ENGINEER';

