# Phase 05 — Field UI, deployment and final docs

**Modules:** none new · **Depends on:** Phase 04

## Goal
Make the workflow demonstrable and reviewable: a simple field page, one-command local run, CI, and documents that match the code.

## In scope
- **Simple field UI** (plain HTML/JS or minimal framework, served by the app or a static folder): login, my jobs, job detail, completion form (devices, materials, photo), an **offline queue in IndexedDB** with retry using the same `sync_id`, and visible states (pending / synced / awaiting office review). Minimal office view is optional: a script or Swagger UI is enough to create/cancel jobs.
- **Demo script** (`docs/demo.md` + Postman/curl collection): (1) complete a job with DevTools *Offline* on, reconnect, watch it sync; (2) resend the same submission → original result; (3) office cancels while engineer offline → `NEEDS_REVIEW` + `409`, office resolves; (4) another branch's ID → 404. Everything runs on the laptop (Wi-Fi off works); optional real phone via LAN IP over http.
- **Deployment:** multi-stage non-root `Dockerfile`; `docker-compose.yml` brings up app + PostgreSQL + RustFS (S3-compatible) with documented env defaults; CI finalised (lint → build/test → dependency scan → image).
- **Docs consolidation:** reconcile `docs/api/openapi.yaml` with springdoc output (remove or mark operations that are design-only); update diagrams if the implementation changed anything and re-export; refresh the README **Implemented vs Designed** table; record the final dependency versions; fill in setup/run/test instructions; AI-tool usage section.
- Light checks: a small seed of a few thousand rows is enough to run `EXPLAIN (ANALYZE)` on the engineer-job and branch-scoped list queries and confirm they use the indexes (a 100k-row seed is optional).

## Out of scope
New features, Kubernetes, real secrets management, the later extensions.

## Tests required
Full suite green in CI on a clean checkout; the demo script runs end-to-end against `docker compose up`.

## Definition of done
- [x] A reviewer can run the project from the README alone (`docker compose up`, open the field page). *The field page is the React app in `../frontend`; the compose run and the scripted demo (17/17) were checked on an isolated, freshly built stack.*
- [x] All six assignment sections and deliverables present; README says clearly what is built vs designed
- [x] Docs, OpenAPI and diagrams match the code; open questions each have an interim approach. *OpenAPI is enforced by `OpenApiConsistencyTest`; the sync sequence diagram was updated and re-exported.*
- [x] You can explain every part (see the AI-usage note in the README). *Needs the author's own read-through; the README lists what was and was not verified.*

## Result
Full `./gradlew clean build` is green: 173 tests, 0 failed or skipped, with lint, Modulith and ArchUnit. Not verified: a real phone, the PWA install prompt, a 100k-row dataset, the Draw.io files in the editor. The plan check used 30,000 jobs (the brief asked for a few thousand).
