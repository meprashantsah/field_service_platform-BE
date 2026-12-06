# 03 — Database design

Covers assignment section 2 (ER diagram, SQL schema/migrations, duplicate and cross-branch prevention).

- **Editable ER (design):** [`diagrams/er-diagram-core.drawio`](diagrams/er-diagram-core.drawio) (key entities). Exports: [PNG](diagrams/exports/er-diagram-core.png) / [PDF](diagrams/exports/er-diagram-core.pdf). All 25 tables are listed below.
- **Editable ER (implemented):** [`diagrams/er-diagram-implemented.drawio`](diagrams/er-diagram-implemented.drawio), the 20 tables the code actually uses (the 5 with status Design below are left out). Exports: [PNG](diagrams/exports/er-diagram-implemented.png) / [PDF](diagrams/exports/er-diagram-implemented.pdf).
- **Migrations (Flyway):** one shared database, one folder `src/main/resources/db/migration/`, plain sequential versions `V<n>__<module>_<description>.sql`: `V1` shared, `V2` branch, `V3` identity, `V4` customer, `V5` catalog, `V6` subscription, `V7` installation, `V8` billing, `V9` audit. The order is the dependency order (later modules reference earlier tables). Each file only creates its own module's tables; the next migration is always highest number + 1. Nothing is deployed yet, so the schema was tidied in place (2026-12-05): the later patches were folded into their module's file and the two triggers that only repeated application rules were dropped (see "Other safeguards").
- **Validation done:** `FlywayMigrationTest` applies all 9 migrations to an empty PostgreSQL database and checks that the 25 documented tables exist; the API tests exercise the constraints, composite FKs and partial unique indexes.

## Table inventory (25 tables) — what each table is for

"Status" shows what the submission builds: **Built** = code and tests; **Seed + read** = filled by seed data and only read by code; **Design** = schema and docs only (see `development-phase/README.md`).

### shared (`V1`)
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `shared_idempotency_key` | Remembers requests that carry an `Idempotency-Key`, so a client retry after a timeout returns the original response instead of repeating the action. | `scope` + `idempotency_key` (unique), `request_hash` (detects same key with a different body), stored `response_status` / `response_body`, `status` (in progress / completed), `expires_at` for cleanup | Built |

### branch (`V2`)
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `branch_branch` | The company's branches. Every customer, job and payment belongs to exactly one branch; this is the unit of access control. | `code` (unique), `name`, `city`, `status` | Built |

### identity (`V3`)
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `identity_user` | Staff accounts (office, managers, engineers, admins) who can log in. | unique lower-case `email`, `password_hash` (never the password), `status`, `failed_login_count` / `locked_until` (login throttling), `last_login_at` | Built |
| `identity_role` | The roles a user can hold: `ADMIN`, `BRANCH_MANAGER`, `OFFICE_STAFF`, `FIELD_ENGINEER`, `CUSTOMER` (reserved). | `code` (unique), `name`, `description` | Built |
| `identity_permission` | The list of fine-grained actions the code checks, e.g. `installation:complete`, `activation:override:approve`. Code checks permissions, not role names. | `code` (primary key), `description` | Built |
| `identity_role_permission` | Which permissions each role has (the permission matrix, seeded by the migration). | `role_id` + `permission_code` | Built |
| `identity_user_branch_grant` | Gives a user a role **in a branch**. All branch-level access is derived from this table; a user with no grant in a branch cannot see its data. | unique `(user_id, branch_id, role_id)`, `created_by` | Built |
| `identity_refresh_token` | Long-lived login tokens, stored only as a hash and rotated on every use, so a stolen token can be revoked. | `token_hash`, `family_id` (a reused token revokes the whole family), `expires_at`, `revoked_at`, `replaced_by` | Built |

### customer (`V4`)
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `customer_customer` | The people or companies who buy services. | human number `customer_number`, `branch_id` (owner branch), `type`, `full_name`, `email`, `phone`, unique `(branch_id, phone)` to stop duplicates, unique `(id, branch_id)` as the target of composite FKs | Built (registered through the API) |
| `customer_service_address` | The addresses where services are installed. A customer can have many, and changing one never affects the others (rule R1). | composite FK `(customer_id, branch_id)`, `label`, address fields, optional `latitude` / `longitude`, `access_notes`, `status` | Built (registered through the API) |

### catalog (`V5`)
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `catalog_plan` | A sellable package (e.g. "Fibre 100 Mbps"), identified by a stable code. Holds no price. | `code` (unique), `name`, `status` | Built |
| `catalog_plan_version` | The commercial terms of a plan at a point in time. A published version never changes; a price or benefit change creates a new version (rule R6). | `version_number`, `status` (DRAFT / PUBLISHED / RETIRED), `price_amount` + `currency`, `billing_period`, `contract_months`, `installation_required` / `payment_required` (drive the activation checks), `benefits` (jsonb), trigger `catalog_plan_version_guard` blocks edits after publishing | Built |

### subscription (`V6`)
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `subscription_service` | One service a customer bought, at one address, on one plan version. Each service is an independent row (rule R1) and carries a **copy of the terms** it was sold under, so later price changes do not affect it. | `service_number`, composite FKs to customer and address, `plan_version_id`, `terms_*` snapshot columns, `status` (PENDING / ACTIVE / SUSPENDED / CANCELLED), `activated_at`, `cancel_reason`; checks keep status and timestamps consistent; a partial unique index allows one PENDING or ACTIVE service per customer, address and plan | Built (created through the API; the lifecycle is design) |
| `subscription_terms_change` | The recorded, approved change of an existing service's terms. Without a row here, the terms of a service cannot move (rule R6). | `from_plan_version_id` → `to_plan_version_id`, `old_terms` / `new_terms` (jsonb), `reason`, `effective_date`, `requested_by` / `approved_by` (must differ), `status` | Design |
| `subscription_activation_override` | An explicitly approved bypass of one activation check (installation or payment) (rule R4). It is its own record, never a flag on the service. | `check_code`, `reason`, `requested_by` / `approved_by` (must differ), `status`, `expires_at`, `consumed_at`; at most one open override per service and check | Design |

### installation (`V7`) — the implemented workflow
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `installation_job` | A visit to install a service. The office creates and assigns it; the engineer completes it. | `job_number`, `service_id` and `customer_id` with `branch_id` (composite FKs), `address_snapshot` (jsonb copy of the address, so later edits don't change the job), `status` (SCHEDULED / ASSIGNED / IN_PROGRESS / COMPLETED / CANCELLED), `assigned_engineer_id`, `scheduled_start` / `scheduled_end`, `version` for optimistic locking; partial uniques: one open job and one completed job per service | Built |
| `installation_job_assignment` | History of who a job was assigned to. It lets an offline engineer learn, on the next sync, that a job was taken away (the "removed" marker). | `job_id`, `engineer_id`, `assigned_by`, `assigned_at`, `unassigned_at`, `unassign_reason` | Built |
| `installation_completion_submission` | One row per attempt by an engineer to complete a job, online or after being offline. The attempt is stored whether or not it can be applied, so nothing is lost or silently overwritten. | unique `(job_id, sync_id)` (a repeated sync is a no-op), `base_version` (job version the engineer saw), `status` (APPLIED / NEEDS_REVIEW / APPROVED / REJECTED), `conflict_reason` (required when in review), `completed_at_client` (device clock, kept as data) vs `received_at` (server time), `result_snapshot`, `request_hash` (SHA-256 of the request body, tells a retry from a different body that reuses a `sync_id`), `resolved_by` / `resolved_at`; partial unique: only one submission per job may take effect | Built |
| `installation_device` | Equipment installed or removed during a completion. | `submission_id`, `device_type`, `manufacturer`, `model`, `serial_number`, `mac_address`, `action` | Built |
| `installation_material` | Materials used during a completion (e.g. cable metres). | `submission_id`, `item_code`, `description`, `quantity` (> 0), `unit` | Built |
| `installation_evidence` | References to evidence files (photos, signatures). The bytes live in object storage; this table only stores metadata. | unique `(job_id, client_file_id)` (an upload retry is safe), unique `storage_key`, `kind`, `content_type`, `size_bytes`, `status` (pending upload / uploaded), `submission_id` once linked | Built |

### billing (`V8`)
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `billing_invoice` | A bill for a service. The amount is copied from the service's terms snapshot, never recalculated from the current plan. | `invoice_number`, `invoice_type` (INITIAL / RECURRING), `status`, `total_amount`, `paid_amount` (never above total), one INITIAL invoice per service (partial unique) | Design |
| `billing_payment` | Money received from a customer, entered manually by staff or reported by a payment provider. | `payment_number`, `amount` (> 0), `method`, `channel` (MANUAL / PROVIDER), `provider` + `provider_event_id` (partial unique: one provider event creates one payment), `status`, `received_at` | Design |
| `billing_payment_allocation` | How a payment is split across invoices. | `payment_id`, `invoice_id`, `amount`, unique `(payment_id, invoice_id)` | Design |

### audit (`V9`)
| Table | Purpose | Key columns / notes | Status |
|---|---|---|---|
| `audit_record` | The append-only history of who did what and when (in the submission build: installation job changes and completion outcomes; the table is generic and would also hold logins, overrides, payments and similar if those were audited). Written in the same transaction as the change. It has no foreign keys, so it can never block or disappear with the data it describes. | `actor_id`, `actor_role`, `branch_id`, `action`, `entity_type` / `entity_id`, `outcome`, `summary` (jsonb before/after), `trace_id`, `ip_address`, `user_agent`; triggers reject UPDATE, DELETE and TRUNCATE | Built |

## Conventions
- UUID primary keys (generated by the app, v7 preferred for index locality; `gen_random_uuid()` default for seeds). Human-facing numbers (`CUS-…`, `SVC-…`, `JOB-…`, `INV-…`, `PAY-…`) come from sequences as column defaults.
- `created_at`/`updated_at timestamptz`; `version bigint` on every concurrently edited table (optimistic locking).
- Money: `numeric(19,4)` + ISO-4217 `char(3)` with a `CHECK` on format. Statuses: `varchar` + `CHECK` (no ordinals).
- Financial and audit data is never hard-deleted.

## Cross-module foreign keys (documented exception)
The project rule is *no cross-module JPA relationships and no cross-module foreign keys unless agreed and documented*. Decision: **DB-level FKs are allowed** between modules — they are plain referential-integrity constraints and composite branch guards, with **no JPA association and no cross-module join in application code**. Trade-off: if a module is extracted into its own service, those FKs must be dropped and replaced by an ID reference plus an application check. `audit_record` deliberately has **no** FKs so audit rows can never block or vanish with the data they describe.

## How the schema enforces the key rules

### Duplicate payment processing
| Mechanism | Constraint |
|---|---|
| Client retry | `shared_idempotency_key UNIQUE (scope, idempotency_key)` |
| One provider event = one payment | partial `UNIQUE (provider, provider_event_id) WHERE provider_event_id IS NOT NULL` on `billing_payment` |
| Channel integrity | `CHECK ((channel='PROVIDER') = (provider IS NOT NULL AND provider_event_id IS NOT NULL))` |
| Over-allocation | `CHECK (paid_amount >= 0 AND paid_amount <= total_amount)`; `UNIQUE (payment_id, invoice_id)`; `amount > 0` |
| Duplicate invoice | partial `UNIQUE (service_id) WHERE invoice_type='INITIAL' AND status<>'CANCELLED'` |

### Duplicate installation completion
| Mechanism | Constraint |
|---|---|
| Repeated sync | `installation_completion_submission UNIQUE (job_id, sync_id)` |
| Only one submission may take effect | partial `UNIQUE (job_id) WHERE status IN ('APPLIED','APPROVED')` |
| Only one completed job per service | partial `UNIQUE (service_id) WHERE status='COMPLETED'` |
| Only one open job per service | partial `UNIQUE (service_id) WHERE status IN ('SCHEDULED','ASSIGNED','IN_PROGRESS')` |
| Conflict must be explained | `CHECK (status <> 'NEEDS_REVIEW' OR conflict_reason IS NOT NULL)` |
| Evidence retry | `UNIQUE (job_id, client_file_id)`, `UNIQUE (storage_key)` |
| Stale update | `version` + `If-Match` / `base_version` |

### Unauthorized cross-branch access
1. **Application:** every ID lookup is branch-scoped (`id = ? AND branch_id IN (allowed)`), out-of-scope → 404.
2. **Database:** `branch_id` is on every branch-owned table and propagated by **composite FKs**: `address (customer_id, branch_id) → customer (id, branch_id)`, `service (customer_id, branch_id)`, `job (service_id, branch_id)`, `invoice/payment (…, branch_id)`, `submission/assignment/evidence (job_id, branch_id)`. A child row therefore cannot name a parent from another branch even through a bug.
3. **Indexes:** `(branch_id, status, created_at DESC)`-style composites make the scoped queries cheap.

### Other safeguards
- Plan version immutability: trigger `catalog_plan_version_guard`.
- Audit append-only: triggers reject `UPDATE`, `DELETE`, `TRUNCATE` on `audit_record`.
- These are the only two triggers: they protect what must never change (the price a customer was sold, the audit trail). Rules that the code already enforces (job status moves in `JobStatus`, one staff branch in `UserService`) live in the code alone, with `CHECK` constraints, `@Version` and the partial unique indexes behind them.
- Four-eyes: `CHECK (approved_by <> requested_by)` on overrides and terms changes.
- State/column consistency: e.g. `status IN ('ACTIVE','SUSPENDED') ⇒ activated_at IS NOT NULL`; `COMPLETED ⇒ completed_at IS NOT NULL`.

## Indexing strategy (examples)
- Branch-scoped lists: `customer (branch_id, status, created_at DESC)`, `service (branch_id, status, created_at DESC)`, `job (branch_id, status, scheduled_start)`, `invoice (branch_id, status, issued_at DESC)`, `payment (branch_id, received_at DESC)`.
- Prefix search: `customer (branch_id, lower(full_name) text_pattern_ops)`, `(branch_id, lower(email))`.
- Engineer pull: `job (assigned_engineer_id, updated_at)`, `assignment (engineer_id, unassigned_at)`.
- Review queue: partial `submission (branch_id, status, received_at) WHERE status='NEEDS_REVIEW'`.
- Every FK column is indexed (the composite FK targets use their `UNIQUE (id, …)` constraints).

## Scale notes
~150k services and ~1M rows/year in the busiest tables are small for PostgreSQL. `audit_record` is the fastest-growing table: partition by month and archive old partitions when it exceeds ~50M rows. `shared_idempotency_key` is cleaned by a scheduled job using `ix_idem_expires_at`. Evidence bytes live in object storage, only metadata in the database.
