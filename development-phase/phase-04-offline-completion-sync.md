# Phase 04 — Completion, evidence and offline sync (the showcase)

**Modules:** `installation` (+ `FileStorage` port in `shared`) · **Depends on:** Phase 03 · Schema: `V7` · Protocol: `docs/07-offline-sync-protocol.md`

## Goal
An engineer completes a job (possibly offline) with device/material details and evidence, and a repeated or delayed submission is handled safely when the office changed the job meanwhile (rules R1, R3, R5).

## Build order
1. Completion with `sync_id` + `base_version` (idempotent), devices and materials, `InstallationCompleted` event.
2. Conflict handling → `NEEDS_REVIEW`, `409`, office resolve endpoint.
3. Evidence upload through the `FileStorage` port (S3-compatible adapter; RustFS locally).
4. Batch endpoint (built).

## In scope
- `POST /installation-jobs/{id}/completions`. One transaction: insert submission `ON CONFLICT (job_id, sync_id) DO NOTHING` → if it already exists return the stored result (`Idempotency-Replayed: true`); `SELECT job FOR UPDATE`; if job is `ASSIGNED`/`IN_PROGRESS`, assigned to the caller and `version == base_version` → `APPLIED` (job `COMPLETED`, devices/materials saved, evidence linked, audit, event); otherwise store as `NEEDS_REVIEW` with a reason (`JOB_CANCELLED | JOB_REASSIGNED | JOB_CHANGED | JOB_ALREADY_COMPLETED`), keep the evidence, audit, return `409 COMPLETION_NEEDS_REVIEW`. Never silently applied, never dropped.
- Validation: serial/MAC formats, positive quantities, duplicate serials in one request, counts limited (devices ≤ 50, materials ≤ 100, evidence ≤ 30); `completed_at_client` stored as data, server `received_at` used for ordering.
- Office: list submissions per job, `POST /installation-completions/{id}/resolve` (`APPROVE` applies if still possible, else `409 SUBMISSION_NOT_REVIEWABLE`; `REJECT`), permissioned and audited.
- Evidence: `POST …/evidence` creates an idempotent slot per `client_file_id` and returns a short-lived pre-signed URL (authorization check first); client uploads to the object store; `POST …/evidence/{id}/uploaded` verifies size/hash/content type. Non-guessable keys; type (JPEG/PNG/PDF) and size (≤ 10 MB) validated; unconfirmed slots expire.
- Batch `POST /installation-completions/batch` (≤ 50, `207` per-item) — optional.
- Never hold a DB transaction across a storage call.

## Out of scope
Inventory/returns, partial completion, engineer-initiated reschedule, notifications delivery.

## Tests required
- Normal completion; validation failures (bad serial, zero quantity, oversized/wrong-type evidence).
- **Same `sync_id` twice → original result, exactly one effect.**
- **Concurrent duplicate submissions** (multi-threaded) → one `APPLIED`.
- Office **cancels** / **reassigns** / **reschedules** while the engineer is offline → `NEEDS_REVIEW` + `409`, job unchanged, evidence kept.
- Stale `base_version`; already-completed job; delayed sync after other edits.
- Engineer cannot complete another engineer's or another branch's job (404).
- Evidence upload retry is idempotent; confirm with wrong hash rejected.
- Resolve: approve applies, approve after further change → `409`, reject leaves job unchanged; unauthorised resolve → `403`.
- DB-level: second effective submission for a job is rejected by constraint.

## Definition of done
- [x] Duplicate completion impossible by DB constraint, proven by the concurrency test
- [x] No stale submission is ever silently applied or discarded
- [x] File storage is behind a port (adapter swap needs no domain change)
- [x] Sync protocol doc and OpenAPI match the behaviour

## Questions to settle
Q4 (strict vs relaxed conflict rule — interim: strict), Q7 (cancel/reschedule rules), max offline duration, evidence rules.
