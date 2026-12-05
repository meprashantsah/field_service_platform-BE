# 07 — Offline sync protocol (field app ⇄ API)

The contract between the field app and the backend for installation work when connectivity is poor or absent. Diagram: [offline sync sequence](diagrams/exports/02-seq-offline-completion-sync.png); job/submission states: [job](diagrams/exports/06-state-installation-job.png), [submission](diagrams/exports/07-state-completion-submission.png).

## Principles
1. **The server is the source of truth for job state; the device is the source of truth for what happened on site.** Neither silently overwrites the other.
2. **Every submission carries a client-generated `syncId` (UUID v4)** created once, when the engineer finishes the job on the device. All retries reuse it.
3. **Optimistic concurrency:** every job has a `version`; the app sends the `baseVersion` it last saw.
4. **Nothing is silently applied or dropped:** a stale submission is stored for office review with its evidence.
5. The device clock is data (`completedAtClient`); ordering uses the server's `receivedAt`.

## Client responsibilities
| Step | What the app does |
|---|---|
| Pull | `GET /installation-jobs/mine?updatedSince=<lastServerTime>`; store each job (`id`, `version`, `addressSnapshot`, schedule) and `serverTime` from the response. Items with `removed: true` are **tombstones** (cancelled or no longer yours): mark them locally and warn the engineer. |
| Work offline | Persist a submission draft in IndexedDB: `syncId`, `baseVersion` (= stored job version), devices, materials, notes, `completedAtClient`, photos (blobs with a `clientFileId` and sha256). |
| Upload evidence | For each photo: `POST /installation-jobs/{id}/evidence` (`clientFileId`, `kind`, `contentType`, `sizeBytes`) → signed URL → `PUT` the file to it with the returned headers → `POST …/evidence/{evidenceId}/uploaded` with the file's `sha256`. Safe to repeat (same `clientFileId` → same slot). Only confirmed files can be attached to a submission. |
| Submit | `POST /installation-jobs/{id}/completions` (or the batch endpoint `POST /installation-completions/batch`, ≤ 50 items, always `207` with one result per item). Keep the draft until a definitive answer arrives. |
| Retry | On timeout/5xx/network error: retry **the same body** with exponential backoff + jitter. Never regenerate `syncId`. |
| Start (optional) | `POST /installation-jobs/{id}/start` moves `ASSIGNED` to `IN_PROGRESS` and bumps the version. **Online only, never queued:** a start made offline would change the version under the engineer's own queued completion and park it as `JOB_CHANGED`. The app shows the button only while connected and no completion is waiting, then stores the returned version. Completing does not require it. |
| Queue order | Submit oldest first; one in-flight submission per job. |

## Server responses and what the app must do

| Response | Meaning | App behaviour |
|---|---|---|
| `201 APPLIED` | Completion accepted, job `COMPLETED` | delete draft, mark job done |
| `200` + `Idempotency-Replayed: true` | Same `syncId` seen before and it had been applied; original result returned | treat as success |
| `409 COMPLETION_NEEDS_REVIEW` (`submission.conflictReason`) | Not applied; stored for office review with its devices, materials and evidence. A retry returns the same `409` (with `Idempotency-Replayed: true`) | **keep the record as "awaiting office"**, show the reason, do not retry; stop editing |
| `404` | Job not visible to you (other branch/assignee) | mark job invalid; tell the engineer to contact the office |
| `400` / `422` | Validation error (field list in `errors`) | let the engineer correct and resubmit (same `syncId` is allowed only for an identical body; a changed body needs a new `syncId`) |
| `401` | Token expired | refresh, then retry |
| `5xx` / network error | Transient | retry the same body with backoff |
| `429` | Rate limit (designed, not built) | honour `Retry-After` |

> Reusing a `syncId` with a **different** body returns `409 SYNC_ID_REUSED`: a corrected submission must use a new `syncId`. The server compares a SHA-256 of the request body, so an identical retry is always recognised.
>
> The replayed result is the **original** one. After the office approves or rejects a parked submission, a retry still returns the original `409`; the app learns the outcome from the job on its next pull (`COMPLETED`, or unchanged).

## Server decision (inside one transaction)
```
check the caller holds or held the job (else 404)
SELECT job FOR UPDATE                              ← all submissions for one job line up here
find submission (job_id, sync_id)                  → found ⇒ return its stored result (same body ⇒ replay, else 409 SYNC_ID_REUSED)
validate serials, evidence (confirmed, caller's, unused)  → 422, nothing stored
INSERT submission, devices, materials; link evidence
IF job.status ∈ {ASSIGNED, IN_PROGRESS} AND job.assignee = caller AND job.version = baseVersion
   → APPLIED: job COMPLETED, audit, event InstallationCompleted → 201
ELSE → NEEDS_REVIEW with reason:
   JOB_CANCELLED | JOB_REASSIGNED | JOB_CHANGED (version moved) | JOB_ALREADY_COMPLETED
   work and evidence kept, audit, event InstallationNeedsReview → 409
store the result on the submission (for replays)
```
The row lock makes a concurrent duplicate wait and then find the stored submission, so there is no race between "check" and "insert". The database still guards the invariant if code ever gets this wrong: `(job_id, sync_id)` is unique, and the partial unique index `uq_submission_one_effective` allows only one `APPLIED`/`APPROVED` submission per job.
The decision is **strict** (any change since `baseVersion` needs review) — safe but may create harmless reviews. Relaxing it (auto-accept when only non-material fields changed) is open question **Q4**.

## Office resolution
`GET /installation-completions` is the review queue (default `NEEDS_REVIEW`, oldest first); `GET /installation-jobs/{id}/completions` lists one job's submissions. `POST /installation-completions/{id}/resolve` with `APPROVE` (applies the completion if the job can still be completed, so the job becomes `COMPLETED`; otherwise `409 SUBMISSION_NOT_REVIEWABLE` and it stays in the queue) or `REJECT` (job unchanged). A submission is decided once. Both are audited; the engineer sees the outcome on the next pull. Approving applies the work as recorded, even if the job was given to someone else meanwhile: the office is making that call.

## Limits and housekeeping (interim)
Photos ≤ 10 MB (JPEG/PNG/PDF), ≤ 30 per submission, ≤ 50 files per job; ≤ 50 devices, ≤ 100 materials; batch ≤ 50; signed upload links last 15 minutes; unconfirmed evidence slots (and their files) are removed after 24 h by an hourly job; `syncId` records are kept for the life of the job. Evidence files are never deleted when a job is cancelled or a submission is rejected.

## Not covered (needs product decisions)
Maximum time a device may stay offline; reconciling equipment left at a job the office cancelled (inventory/returns); partial completion (some devices installed, job not finished); engineer-initiated reschedule from the field.
