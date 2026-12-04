# 04 — Security, access control and quality

Covers assignment section 4: authentication, role/branch permissions, sensitive data, audit history and the test strategy.

## Authentication
- `POST /auth/login` → 15-minute JWT access token + rotating refresh token. Refresh tokens are stored **hashed** (`identity_refresh_token.token_hash`), single use; presenting an already-used token revokes the whole `family_id` (theft detection).
- Passwords hashed with Argon2id (bcrypt fallback) through Spring's `PasswordEncoder`; never logged or returned (`password` is `writeOnly` in the API spec).
- Login throttling and temporary lockout (`failed_login_count`, `locked_until` → `423`); rate limiting on login and the provider callback endpoint (`429`).
- Machine-to-machine: provider callbacks use HMAC signature verification, not user tokens. Secrets come from environment/secret manager only.
- Stateless API, so CSRF protection is disabled **only because** tokens travel in the `Authorization` header (documented decision); CORS is a strict allow-list.

## Authorization = permission AND branch scope
1. **Permission (what).** Default deny; method security on every use case with permission names such as `installation:complete`. The initial matrix is seeded by `identity` migration (26 permissions, 5 roles):

| Role | Purpose | Notable permissions |
|---|---|---|
| `ADMIN` | Platform administration | `branch:manage`, `user:manage`, `plan:manage`, `audit:read` — **no customer data without a branch grant** |
| `BRANCH_MANAGER` | Runs a branch | all operational permissions, `activation:override:approve`, `service:terms-change:approve`, `installation:review`, `service:cancel` |
| `OFFICE_STAFF` | Daily operations | customers, services, jobs, invoices, payments, override **requests** |
| `FIELD_ENGINEER` | Field work | only `installation:read-assigned`, `installation:complete` |
| `CUSTOMER` | Reserved | none today |

2. **Branch scope (where).** A user's branches come from `identity_user_branch_grant` (a role *per branch*), loaded into `CurrentUser` per request. Scope is enforced **in the data-access path** (scoped repository methods / a mandatory `BranchScopeSpecification`), never only in controllers. An out-of-scope or missing record both give **404**; a missing permission gives **403**. Engineers are further limited to jobs assigned to them. ArchUnit rules forbid unscoped `findById` on branch-owned repositories.
3. **Database backstop.** Composite foreign keys propagate `branch_id`, so a child row cannot reference a parent in another branch.

## Sensitive data
| Data | Handling |
|---|---|
| Passwords, refresh tokens | Hashed at rest; never logged or returned |
| Personal data (name, phone, email, address) | Not logged (only IDs); masked in responses/exports for roles without full PII access; TLS in transit |
| Card/bank data | **Not stored at all** (provider tokens/references only) |
| Evidence files | Private bucket, non-guessable keys, short-lived pre-signed URLs issued only after a branch/assignment check; content-type/size limits; sha256 verified |
| Secrets (JWT key, DB, S3, HMAC) | Environment variables / secret manager; never in the repo or `application*.yml` |
| Logs | Structured JSON with `traceId`, user/branch IDs and business keys only; request bodies are not logged |

## Audit history
`audit_record` is append-only (database triggers reject `UPDATE`/`DELETE`/`TRUNCATE`) and is written **in the same transaction** as the change it describes, so a change without an audit row — or an audit row for a rolled-back change — cannot exist. Each row has actor, role, branch, action, entity type/id, outcome (`SUCCESS`/`DENIED`/`FAILURE`), a before/after `summary` (no secrets or raw PII), `trace_id`, IP and user agent.
**Audited in the submission build (kept deliberately small):** installation job create, assign/reassign, reschedule and cancel; and every completion outcome — applied, parked for review (`NEEDS_REVIEW`), approved, rejected. These are the business actions of the one implemented workflow and make the offline-conflict story provable. Login events (success, failure, lockout, logout, token revocation) are **not** audited in this build; login throttling and token rotation still work without them.

**Designed, not built (the modules are design only):** plan publication, terms changes, service state changes incl. activation, overrides (request/approve/reject/consume), payment recording/allocation, role/grant changes, and cross-branch denials. The same `audit_record` table and `AuditPort` would serve them unchanged.

`GET /audit-records` is permission- and branch-scoped with keyset pagination.

## Test strategy
Real PostgreSQL via Testcontainers (never H2: constraints, locks and `ON CONFLICT` must be real). Pyramid: unit tests for state machines/policies, module tests (`@ApplicationModuleTest`), a few end-to-end API tests, plus Spring Modulith `verify()`, ArchUnit rules and a "Flyway migrates an empty DB" test.

The implemented workflow (Option B) must cover, at minimum:

| Required by the brief | Test cases |
|---|---|
| Normal flow | register → service → job → assign → offline completion → applied → (with billing) activation |
| Validation failures | missing/duplicate serial numbers, quantity ≤ 0, bad MAC, oversize/unsupported evidence, missing `syncId`/`baseVersion`, wrong status transition |
| Duplicate requests | same `syncId` twice → same response/one effect; **concurrent** duplicates (multi-threaded) → one effect; same `Idempotency-Key` with different body → 422; evidence retry idempotent |
| Permission checks | engineer without `installation:complete`; engineer completing someone else's job; **cross-branch ID tampering → 404** for each resource type; office user without `installation:review` cannot resolve |
| Failure / edge cases | job **cancelled** while offline → `NEEDS_REVIEW` + 409, evidence kept; job **reassigned**; stale `baseVersion`; completing an already-completed job; resolve approve/reject; storage unavailable on evidence confirm; transaction failure mid-completion rolls back everything (no partial device rows) |

Tests are deterministic (injected `Clock`, no sleeps), named by behaviour, and use builder-based test data.

## Quality gates (CI)
Compile with warnings on → Spotless/Checkstyle → unit + integration tests → Modulith/ArchUnit → dependency vulnerability scan → image build. See [05-deployment-and-ci.md](05-deployment-and-ci.md).
