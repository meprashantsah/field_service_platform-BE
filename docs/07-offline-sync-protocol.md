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
| Pull | `GET /engineer/installation-jobs?updatedSince=<lastServerTime>`; store each job (`id`, `version`, `addressSnapshot`, schedule) and `serverTime` from the response. Items with `removed: true` are **tombstones** (cancelled or no longer yours): mark them locally and warn the engineer. |
| Work offline | Persist a submission draft in IndexedDB: `syncId`, `baseVersion` (= stored job version), devices, materials, notes, `completedAtClient`, photos (blobs with a `clientFileId` and sha256). |
| Upload evidence | For each photo: `POST /installation-jobs/{id}/evidence` → pre-signed URL → `PUT` the file → `POST …/evidence/{evidenceId}/uploaded`. Safe to repeat (same `clientFileId` → same slot). |
| Submit | `POST /installation-jobs/{id}/completions` (or the batch endpoint `POST /sync/installation-completions`, ≤ 50 items). Keep the draft until a definitive answer arrives. |
| Retry | On timeout/5xx/network error: retry **the same body** with exponential backoff + jitter. Never regenerate `syncId`. |
| Queue order | Submit oldest first; one in-flight submission per job. |

## Server responses and what the app must do

| Response | Meaning | App behaviour |
|---|---|---|
| `200 APPLIED` | Completion accepted, job `COMPLETED` | delete draft, mark job done |
| `200` + `Idempotency-Replayed: true` | Same `syncId` seen before; original result returned | treat as success |
| `409 COMPLETION_NEEDS_REVIEW` (`reason`) | Not applied; stored for office review with evidence | **keep the record as "awaiting office"**, show the reason, do not retry; stop editing |
| `404` | Job not visible to you (other branch/assignee) | mark job invalid; tell the engineer to contact the office |
| `400` / `422` | Validation error (field list in `errors`) | let the engineer correct and resubmit (same `syncId` is allowed only for an identical body; a changed body needs a new `syncId`) |
| `401` | Token expired | refresh, then retry |
| `409 REQUEST_IN_PROGRESS` / `5xx` / network error | Transient | retry with backoff |
| `429` | Rate limit | honour `Retry-After` |

> Reusing a `syncId` with a **different** body returns `409`/`422` (idempotency mismatch): a corrected submission must use a new `syncId`.

## Server decision (inside one transaction)
```
INSERT submission (job_id, sync_id) ON CONFLICT DO NOTHING  → conflict ⇒ return stored result
SELECT job FOR UPDATE
IF job.status ∈ {ASSIGNED, IN_PROGRESS} AND job.assignee = caller AND job.version = baseVersion
   → APPLIED: job COMPLETED, devices/materials stored, evidence linked, audit, event InstallationCompleted
ELSE → NEEDS_REVIEW with reason:
   JOB_CANCELLED | JOB_REASSIGNED | JOB_CHANGED (version moved) | JOB_ALREADY_COMPLETED
   evidence kept, audit, event InstallationNeedsReview → 409
```
The decision is **strict** (any change since `baseVersion` needs review) — safe but may create harmless reviews. Relaxing it (auto-accept when only non-material fields changed) is open question **Q4**.

## Office resolution
`POST /installation-completions/{id}/resolve` with `APPROVE` (applies the completion if the job can still be completed; otherwise `409 SUBMISSION_NOT_REVIEWABLE`) or `REJECT` (job unchanged). Both audited; the engineer sees the outcome on the next pull.

## Limits and housekeeping (interim)
Photos ≤ 10 MB (JPEG/PNG/PDF), ≤ 30 per submission; ≤ 50 devices, ≤ 100 materials; batch ≤ 50; unconfirmed evidence slots expire after 24 h; idempotency/`syncId` records are kept for the life of the job.

## Not covered (needs product decisions)
Maximum time a device may stay offline; reconciling equipment left at a job the office cancelled (inventory/returns); partial completion (some devices installed, job not finished); engineer-initiated reschedule from the field.
