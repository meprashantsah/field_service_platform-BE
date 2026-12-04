# 01 — Solution design

Covers assignment section 1: architecture, entities, main workflow and the important design choices.
Diagrams: [architecture](diagrams/exports/architecture.png) · [core ER](diagrams/exports/er-diagram-core.png) · [workflow](diagrams/exports/01-workflow-end-to-end.png) (sources in `diagrams/`).

## 1. Scope and assumptions

| # | Assumption |
|---|---|
| A1 | ~100,000 customers, avg ~1.5 services each (~150k services), several thousand daily users (office staff + engineers; peak ≈ 50 requests/s). |
| A2 | ~600 installation jobs/day, ~5 evidence files per job (≤ 10 MB each, typically 2–3 MB) → ~3,000 files/day in object storage with a retention/lifecycle policy. |
| A3 | Branches are independent operating units; every customer belongs to **exactly one** branch for life (see open question Q5). |
| A4 | Customers do **not** log in (staff-operated); the `CUSTOMER` role is reserved for a later self-service phase (Q8). |
| A5 | Payments are recorded manually by staff; a payment provider integration is **design-only** here (no provider is named in the brief). |
| A6 | Engineers use a mobile web app that can queue work offline; connectivity returns within days, not weeks. |
| A7 | One PostgreSQL primary is enough (a few hundred GB over years); read replicas and partitioning are future options. |

All business decisions that cannot be assumed safely are in [`../development-phase/00-requirements-and-decisions.md`](../development-phase/00-requirements-and-decisions.md) (questions Q1–Q9, each with an interim approach).

## 2. Architecture choice: modular monolith

**Decision:** one Spring Boot 4.1 / Java 25 application, one PostgreSQL database, strict module boundaries.

**Why not microservices:** the critical flows are strongly transactional (payment → allocation → activation; completion → job state → audit). In a monolith these are ACID local transactions; across services they would need sagas, eventual consistency and distributed tracing for a ~100k-customer system a small team operates. The load (≈ 50 rps peak) is far below what a single well-indexed node serves.

**How we keep the option open:** each module owns its tables, migrations, API facade and events; modules reference each other **by ID only** and talk through facades or domain events; Spring Modulith `verify()` and ArchUnit fail the build on violations. Any module can later move behind RabbitMQ or become its own service.

Modules: `identity`, `branch`, `customer`, `catalog`, `subscription`, `installation`, `billing`, `notification`, `audit`, plus a tiny `shared` kernel. Allowed dependencies are declared in each module's `package-info.java` and verified by Spring Modulith: `subscription → catalog, customer`; `installation → subscription, customer`; `billing → subscription, customer`; everything may use `shared`; cycles are broken with events.

### Runtime view (see architecture diagram)
- **Clients:** web operations panel (office staff) and a mobile-friendly field app (PWA with an offline queue).
- **Backend:** REST API layer (Spring Security, idempotency filter, validation, RFC 7807 errors) → module application services → PostgreSQL.
- **Object storage (S3-compatible, RustFS locally):** evidence photos/signatures; clients upload directly using **pre-signed URLs**, so large files never pass through the app.
- **Background jobs:** `@Scheduled` tasks for idempotency-key cleanup, event retry, evidence-slot cleanup, stuck-event sweep.
- **Queue:** in-process Spring Modulith events (with a persistent publication registry) now; **RabbitMQ** later via a transactional outbox, with no domain-code change.
- **External services:** payment provider (design only, signed callbacks), email/SMS (stub).

## 3. Main data entities
Full detail in [03-database.md](03-database.md) and the [core ER diagram](diagrams/exports/er-diagram-core.png).

| Area | Entities |
|---|---|
| Access | `identity_user`, `identity_role`, `identity_permission`, `identity_user_branch_grant` (role **per branch**), `identity_refresh_token`, `branch_branch` |
| Customer | `customer_customer` (one owning branch), `customer_service_address` (many per customer) |
| Catalog | `catalog_plan`, `catalog_plan_version` (immutable once published) |
| Subscription | `subscription_service` (+ **terms snapshot**), `subscription_terms_change`, `subscription_activation_override` |
| Installation | `installation_job` (+ address snapshot), `installation_job_assignment` (history), `installation_completion_submission` (idempotent sync attempts), `installation_device`, `installation_material`, `installation_evidence` |
| Billing | `billing_invoice`, `billing_payment`, `billing_payment_allocation` |
| Cross-cutting | `audit_record` (append-only), `shared_idempotency_key` |

## 4. Main workflow (registration → installation → payment → activation)
See the [workflow diagram](diagrams/exports/01-workflow-end-to-end.png).

1. **Register customer** (office): `POST /customers` with an `Idempotency-Key`; the customer is bound to a branch the caller belongs to.
2. **Add address(es):** each service address is independent.
3. **Create service:** pick an address and a **published plan version**; the version's terms are copied into the service (`PENDING`).
4. **Create installation job:** the address is snapshotted; office assigns an engineer (`ASSIGNED`).
5. **Engineer** pulls assigned jobs (incrementally), installs on site (possibly offline), then **syncs the completion** with a `syncId` and `baseVersion` (see [offline sync protocol](07-offline-sync-protocol.md)). If the job changed meanwhile, the submission is parked as `NEEDS_REVIEW` and the office decides.
6. **Billing:** an initial invoice is generated **from the terms snapshot**; payment is recorded (idempotently) and allocated to the invoice.
7. **Activation:** `POST /services/{id}/activate` re-checks the policy under a lock: installation completed **and** payment satisfied (per the plan's `installationRequired` / `paymentRequired` flags), or each failing check is covered by an approved, unexpired override. The service becomes `ACTIVE`; audit record and `ServiceActivated` event are written.

## 5. Important design choices

### Authentication
Short-lived JWT access tokens (15 min), rotating refresh tokens stored **hashed** (reuse of a revoked token revokes the whole family), Argon2id/bcrypt password hashing, login throttling and temporary lockout. Provider callbacks authenticate with an HMAC signature instead of a user token.

### Authorization
Two layers, both mandatory: **(1) permission** (`@PreAuthorize("hasAuthority('installation:complete')")`, default deny; 26 permissions mapped to 5 roles in the identity migration) and **(2) object-level branch scope** applied in the data-access path. Detail in [04-security-and-quality.md](04-security-and-quality.md).

### Validation
Bean Validation on request DTOs (shape, length, format) **plus** domain validation inside aggregates (state transitions, invariants) **plus** database constraints (`CHECK`, `UNIQUE`, composite FKs) as the last line of defence. Input limits (body size, array sizes, file size/type) are explicit.

### Error handling
One global handler produces RFC 7807 `application/problem+json` with a stable `code` (e.g. `VERSION_CONFLICT`, `ACTIVATION_CHECKS_FAILED`), a `traceId`, and field errors for validation. No stack traces or SQL leak. Typed exceptions in the domain (`NotFoundException`, `ConflictException`, `BusinessRuleViolation`) map to 404 / 409 / 422. Out-of-scope records are **404**, never 403.

### Where transactions are required
One transaction = one aggregate change plus its audit row (and later its outbox row). Never across an external call or a file upload.

| Use case | Inside one transaction |
|---|---|
| Submit completion | idempotency insert on `(job_id, sync_id)` → lock job → decide applied/needs-review → job state, devices, materials, evidence links → submission row → audit |
| Resolve conflict | lock submission + job → apply or reject → audit |
| Record payment | idempotency insert → payment row → allocation rows → invoice `paid_amount`/status → audit |
| Provider callback (design) | one tx: insert the payment keyed by `(provider, provider_event_id)` (duplicate → ack, stop) → lock payment → monotonic transition → allocation → audit |
| Activate service | lock service → evaluate policy via facades → state change → consume overrides → audit |
| Publish plan version | check draft → set `PUBLISHED`, `effective_from`, `published_at` |
| Approve terms change / override | lock row → check requester ≠ approver → state change → audit |

### Concurrency and retries
`version` columns (optimistic locking) on every contended aggregate; `If-Match` on updates; `SELECT … FOR UPDATE` only where an invariant spans rows (job completion, activation, allocation). Idempotency is guaranteed by **unique constraints**, not by application checks.

### Events
Domain events (`InstallationCompleted`, `InstallationNeedsReview`, `PaymentAllocated`, `ServiceActivated`, …) are published after commit; listeners (notification, activation attempts) are idempotent and re-check state rather than trusting the event.

## 6. Known gaps in the design (documented, not hidden)
See the README's *Known limitations* and the open questions Q1–Q9 in `development-phase/00-requirements-and-decisions.md`.
