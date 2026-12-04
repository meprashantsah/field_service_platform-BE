# Phase 02 — Identity, branch scope & audit

**Modules:** `identity`, `branch`, `audit`, `shared` (security context, idempotency), read-only `customer` / `subscription` · **Depends on:** Phase 01

## Goal
Authenticated users with roles and **branch-level access** that cannot be bypassed by changing an ID (rule R5), plus the audit trail and idempotency building blocks the installation workflow needs.

## In scope
- **Auth:** login, short-lived JWT access token, rotating refresh token, logout/revocation, login throttling, password hashing (Argon2id/bcrypt). Schema already exists (`V3`).
- **Roles used:** `OFFICE_STAFF`, `BRANCH_MANAGER`, `FIELD_ENGINEER`, `ADMIN` (others exist in the seed but have no endpoints). Permission names from the seeded matrix; default-deny `@PreAuthorize` on permissions.
- **Branch scope:** `branch` module (`BranchFacade` resolves a user's branch ids); `CurrentUser` in `shared`; a **`BranchScopeSpecification`** / scoped repository methods used by every branch-owned query. Out-of-scope or unknown IDs → **404**. Lists filtered to the caller's branches; `branchId` can only narrow. Engineers additionally see only jobs assigned to them.
- **Audit:** `AuditPort` in `shared`, implemented by `audit`; written **in the same transaction** as the change; append-only (DB triggers already exist in `V9`); permissioned, paginated read endpoint `GET /audit-records` (keyset). **Audit scope in the submission is only the installation job actions (Phase 03) and completion outcomes (Phase 04); login events are not audited** — this phase builds the port, table access and read API, and proves them with a test entity.
- **Idempotency:** `Idempotency-Key` decorator (filter/aspect) over `shared_idempotency_key` (`V1`): same key + same payload → replay stored response with `Idempotency-Replayed: true`; different payload → `422`; concurrent same key → one wins, other `409`. Used by job creation in Phase 03.
- **Dev seed data** (loaded only when enabled by a config flag, never a prod migration): 2 branches, a user per role (engineers in both branches), customers with addresses, one plan version, services in `PENDING` — enough for the demo and tests. Read-only `CustomerFacade` / `SubscriptionFacade` lookups (entities + repository + facade; **no controllers**) so `installation` can fetch a service and snapshot its address by ID.
- Logging with `traceId`; no secrets/tokens/PII in logs.
- **Decisions made at the start of this phase** (see the Assumption log):
  - An `ADMIN` may also hold a branch role (e.g. manager of one branch). Self-granting is allowed; `identity_user_branch_grant.created_by` records who created each grant. No separate `SUPER_ADMIN` now; role/permission editing is a documented extension (`later-extensions.md`).
  - A user's permissions come from the database on **every request** (not from the token), so role changes and disabled users take effect immediately. Data permissions apply **per branch**: a branch is in scope for `X` only if the user's role in that branch has `X`.
  - Passwords use bcrypt (no extra dependency). Logout revokes all of the user's refresh tokens. Login rate limiting (429) is designed only; lockout is built.
  - Idempotency hashes the raw request body; same bytes = same payload.

## Out of scope
Customer/plan/service CRUD, user-admin screens (use seed), SSO, customer-facing login.

## Tests required
Login success/failure/lockout; token expiry/refresh/rotation/revocation; tampered/expired JWT; permission allow/deny per role; **branch A user requesting branch B's record by ID → 404** and list excludes it; scope mechanism demonstrated on a throwaway scoped entity; idempotency (replay, different payload, **concurrent duplicates multi-threaded**); audit row rolls back with the failed transaction and has no update/delete path; validation errors shape.

## Definition of done
- [x] Every endpoint is default-deny (`anyRequest().authenticated()` + ArchUnit rule: every endpoint has `@PreAuthorize`)
- [x] One reusable branch-scope mechanism, proven by tests (`BranchScopeSpecification`, `BranchScopeTest`)
- [x] Idempotency guaranteed by the unique constraint, not an app check (`IdempotencyTest`, incl. concurrent duplicates)
- [x] Audit atomic with the change; permission matrix documented (Q9) (`AuditTest`; matrix in `V3`)
