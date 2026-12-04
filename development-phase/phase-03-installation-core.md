# Phase 03 — Installation core (jobs and engineer view)

**Modules:** `installation` · **Depends on:** Phase 02 · Schema: `V7`

## Goal
Office staff manage installation jobs; engineers see their assigned jobs, including changes made while they were offline.

## In scope
- `InstallationJob` aggregate: service id, customer id, **address snapshot copied at creation** (rule R1), branch, assigned engineer, scheduled window, `@Version`. State machine `SCHEDULED → ASSIGNED → IN_PROGRESS → COMPLETED`, plus `CANCELLED` (explicit transition table, illegal moves rejected). Conflicts are **not** a job state (they live on the completion submission, Phase 04).
- Office APIs (see `docs/api/openapi.yaml`): create (`Idempotency-Key`, one open job per service by DB constraint → `409 JOB_ALREADY_EXISTS`), assign/reassign (engineer must hold a grant in the job's branch), reschedule, cancel (reason required). Every change bumps the version, writes `installation_job_assignment` history where relevant, and an audit record.
- Engineer APIs: `GET /engineer/installation-jobs?updatedSince=` — only jobs assigned to the caller, branch-scoped; **tombstones** (`removed: true`) for jobs cancelled/reassigned since `updatedSince`; response carries `serverTime`. Job detail with `version` / `ETag`.
- Office list/detail with filters (status, date, engineer), paginated (default 20, max 100, sort allow-list).
- Events (Modulith): `InstallationCancelled`, `InstallationAssigned` (small immutable records, ids only).
- `InstallationFacade` with just what is needed (e.g. job status by service id).

## Out of scope
Completion/sync/evidence (Phase 04), inventory, route optimisation, notifications.

## Tests required
State-machine unit tests (every legal and illegal transition); create/assign/reschedule/cancel happy paths; validation failures; **duplicate create with same `Idempotency-Key` → one job**; second open job for the same service → `409`; stale `If-Match` → `409`; engineer cannot see unassigned or other-branch jobs (404); assigning an engineer outside the branch rejected; tombstone appears after cancel/reassign; list pagination and branch filtering.

## Definition of done
- [ ] Illegal transitions impossible in code and (where possible) by DB constraint
- [ ] Engineer sees cancelled/reassigned jobs as tombstones via `updatedSince`
- [ ] All changes audited in the same transaction
- [ ] OpenAPI examples match the real responses
