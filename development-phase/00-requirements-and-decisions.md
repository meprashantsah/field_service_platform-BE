# 00 — Requirements, domain rules and open decisions

Source: `Full_Stack_Engineering_Assignment.pdf` (practical system design + one working end-to-end workflow). It is graded on **sound engineering decisions and a correctly implemented workflow, not volume of boilerplate**. Keep everything small, explicit and defensible. Engineering standards live in `../CLAUDE.md`; this file holds the *business* side.

## Product in one paragraph
A **subscription and field-service platform** for customers, office staff and field engineers: customer registration → service plans → installation visits → payments → service activation → basic support. Clients: a web **operations panel** and a **mobile-friendly field interface**; engineers may work with poor or no connectivity.

## Assumptions
- Scale: ~100,000 customers, several thousand daily users → one well-tuned PostgreSQL + one deployable is enough.
- Architecture: **modular monolith** (small team, strongly transactional workflows, simplest thing that scales to the stated load). RabbitMQ added in a later phase.
- Extra assumptions made during development are appended below under "Assumption log".

## Module map
| Module | Responsibility | In the submission build |
|---|---|---|
| `shared` | Kernel only: ids, `Clock`, error model, idempotency, audit port, security context | Built |
| `identity` | Users, roles, permissions, authentication, tokens | Built |
| `branch` | Branches, branch-scope resolution | Built |
| `installation` | Installation jobs, assignment, completion, devices/materials, evidence, offline sync | **Built (showcase)** |
| `audit` | Append-only audit records | Built |
| `customer` | Customers, contacts, service addresses | Read-only lookups over seed data |
| `subscription` | A customer's service at an address, terms snapshot, lifecycle, activation policy, overrides | Read-only lookups over seed data; rest is design |
| `catalog` | Plans, plan versions (price + benefits) | Design only |
| `billing` | Invoices, payments, allocations, provider callbacks | Design only |
| `support` | Tickets and comments (basic) | Design only; no schema or API (dropped 2026-12-03) |
| `notification` | Outbound email/SMS, event-driven | Design only |

See `README.md` (this folder) for the scope decision and `later-extensions.md` for what is not built.

Intended dependency direction (declared in each `package-info.java`): `subscription → catalog, customer`; `installation → subscription, customer`; `billing → subscription, customer`; everything may use `shared`. Cycles are resolved with events.

## Domain rules (invariants)
Each rule is enforced in the domain/application layer **and** backed by a DB constraint where possible; each needs a test.

### R1 — Multiple services/addresses per customer
A customer has many service addresses and many services; each service references one address (by ID) and one plan version. Services are independent aggregates: changing, suspending or cancelling one must never alter another service, the customer or other addresses. Address data is **snapshotted onto the installation job**.

### R2 — Duplicate/delayed callbacks and client retries
- Retryable mutating endpoints accept `Idempotency-Key`; unique `(key, scope)`; same key + same payload replays the stored response, different payload is rejected.
- Provider callbacks dedupe on unique `(provider, provider_event_id)`: **insert first, process after**; duplicates return `200` without reprocessing.
- Callbacks may be late/out of order: monotonic state machine; terminal states don't move backwards without an explicit audited rule.
- Verify signature; store raw payload; ack only after durable record.

### R3 — Offline installation completion vs. office changes
- Field app sends a client UUID `sync_id` and the job `version` it saw; unique `(job_id, sync_id)` makes re-sync a no-op returning the original result.
- If the office cancelled/reassigned/rescheduled meanwhile, the submission is **neither silently applied nor dropped**: stored as `CONFLICT`/`NEEDS_REVIEW` with evidence kept, office notified, client gets `409` with a machine-readable reason.
- `@Version` on jobs/services; device timestamp kept as data (`completed_at_client`), server records `received_at`.
- Evidence uploads are separate, resumable and idempotent (content hash / client file id).

### R4 — Activation gate
A service becomes `ACTIVE` only when the `ActivationPolicy` passes: required installation `COMPLETED` (accepted, not in conflict) **and** required payment checks satisfied. The only bypass is an **explicit override** record: `requested_by`, `approved_by` (must differ, must hold permission), reason, scope, optional expiry, audit entry. Activation is one transaction that **re-checks the policy under lock**.

### R5 — Roles and branch-level access
Users belong to one or more branches with a role per grant. Every branch-owned record carries `branch_id`. Scoping is applied **in the data-access path**; out-of-scope records return **404** (not 403). Lists are filtered to the caller's branches; a `branchId` param can only narrow. Engineers additionally see only jobs assigned to them. Nested IDs must belong together. Identity/branch never come from the request body.

### R6 — Price and benefit changes
Plans are immutable once sold: a change creates a **new plan version**. A subscription stores a **snapshot of its terms** (price, currency, billing period, benefits, contract length) plus `plan_version_id`. Moving to new terms requires an **explicit, audited change record** (who, when, reason, old → new, effective date). Invoice lines copy price at generation; history is never recomputed from current plans.

## Open business decisions — do NOT silently assume
When code depends on one, stop, add it to the Assumption log with an interim approach, and ask.

| # | Question | Interim approach |
|---|---|---|
| Q1 | Payment checks for activation: full invoice paid or deposit? Manual verification of bank transfer/cash? Refunds/chargebacks after activation? | Full first invoice paid & allocated; manual payments recorded by office with approval |
| Q2 | Overrides: who requests vs approves, expiry, allowed for installation, payment or both? | Request and approve by different users; approver needs `activation:override:approve`; scoped per check; default expiry required |
| Q3 | Price/plan change for existing subscribers: when it applies, who authorizes, pro-rating? | Applies from next billing cycle; manager approval; no pro-rating |
| Q4 | Offline conflict: office wins, engineer wins, or manual review? | Manual review; nothing auto-applied |
| Q5 | Cross-branch work: customer in several branches, staff in several, loaned engineers? | Each record has exactly one owning branch; staff may hold grants in several branches |
| Q6 | Over/under/late payments, multi-invoice allocation order, payments for cancelled services | Oldest-invoice-first; overpayment kept as unallocated credit; payments on cancelled services flagged for review |
| Q7 | Cancellation/reschedule rules, fees, equipment recovery | Cancel/reschedule allowed until job `COMPLETED`; fees out of scope |
| Q8 | Customer self-service scope, retention/deletion, which payment provider(s) (PDF names none) | Staff-operated only; generic provider adapter with a fake/sandbox provider |
| Q9 | Role/permission matrix per role and branch | Seeded matrix (`V3`); documented in `docs/04-security-and-quality.md`; reviewed in Phase 05 |

## Implemented workflow (assignment requirement)
Build **one** end-to-end workflow in depth, with tests and where practical a simple UI:
- **Option A — Payment handling:** accept a payment notification, handle duplicates safely, record status, allocate to an invoice/service.
- **Option B — Installation completion:** engineer completes a job, records device/material details and evidence, safely syncs repeated or delayed submissions.

**Status: DECIDED — Option B (installation completion & offline sync)**, chosen 2026-12-02 and **narrowed 2026-12-03**: only Option B is implemented (Phases 03–04). Billing, activation, plans, support and RabbitMQ are **design only** (docs, diagrams, OpenAPI, SQL) and listed in `later-extensions.md`; the payment-callback rules (R2) and the activation gate (R4) are documented and reflected in the schema. See the Assumption log.

## Required quality items
- Tests: normal flow, validation failures, duplicate requests, permission checks, ≥2 failure/edge cases.
- Explain authentication, role/branch permissions, sensitive data and audit history.
- Dockerfile or Compose + a simple CI outline (build, lint, test).
- Identify **three** likely performance/reliability risks and how to monitor/investigate them (initial candidates: payment callback pipeline; offline sync/evidence uploads; branch-scoped list queries at scale).
- README/report: assumptions, architecture choices, trade-offs, known limitations, next improvements; unclear requirements documented as question + interim approach.

## Submission deliverables
| Deliverable | Format / planned location |
|---|---|
| Solution overview and assumptions | `README.md` (+ `docs/`) |
| Architecture and workflow diagrams | Editable Draw.io or Mermaid **source** + exported image/PDF in `docs/diagrams/` (screenshots alone are not acceptable) |
| ER diagram and DB schema | Editable diagram source + SQL migrations in `src/main/resources/db/migration/` (`V1`…`V11`) |
| API specification | `docs/api/openapi.yaml` (checked against the code by `OpenApiConsistencyTest`; design-only operations marked) |
| Working implementation and tests | This repo with setup instructions |
| Deployment setup | `Dockerfile`, `docker-compose.yml`, CI outline |

**AI tool usage:** AI tools may be used as development aids, but the README must state which tools were used and for what, and the author must be able to understand, validate and defend every part.

## Assumption log
_Append entries as `YYYY-MM-DD — phase — decision — reason`._

- 2026-12-02 — planning — **Option B chosen** as the fully implemented workflow — no external dependency (no payment provider, runs fully locally with PostgreSQL + MinIO); showcases offline sync, optimistic locking and conflict handling.
- 2026-12-02 — planning — _(superseded 2026-12-03: billing is now design only)_ **Billing built thin**: invoice from terms snapshot, manual payment recording (idempotent), allocation, `isPaymentSatisfied`. No provider integration. The callback design (inbox, unique `(provider, provider_event_id)`, signature check, out-of-order tolerance) is documented and the schema carries the unique constraint; endpoint/fake provider is an optional stretch.
- 2026-12-02 — planning — **Demo plan:** run everything on the presenter's laptop (works with Wi-Fi off; internet is only needed for the screen share). Main demo = browser mobile-emulation with the DevTools *Offline* toggle; optional = real phone on the same Wi-Fi via the laptop's LAN IP (http, so no service workers/camera); backup = scripted API run (Postman/curl).
- 2026-12-02 — planning — Q8 interim: no payment provider in scope; automated tests never depend on an external sandbox.
- 2026-12-03 — plan review — **Conflicts live on the completion submission**, not on the job (`APPLIED | NEEDS_REVIEW | APPROVED | REJECTED`); job states stay `SCHEDULED/ASSIGNED/IN_PROGRESS/COMPLETED/CANCELLED` — keeps the office's view separate from the engineer's attempt.
- 2026-12-03 — plan review — **Strict conflict rule** (Q4 interim): any change to the job since the engineer's `base_version` sends the submission to review. Safe but may over-trigger; revisit after the first demo.
- 2026-12-03 — plan review — **Incremental job pull with tombstones** (`updatedSince`) plus `installation_job_assignment` history, so offline engineers learn about cancelled/reassigned jobs.
- 2026-12-03 — plan review — Plan versions carry `installation_required` / `payment_required` flags, copied into the service's terms snapshot, and drive the activation checks (answers "what counts as required").
- 2026-12-03 — plan review — **DB-level FKs across modules are allowed** (composite `(parent_id, branch_id)` FKs propagate branch ownership); still no JPA cross-module relations. Documented in `docs/03-database.md`; CLAUDE.md rule updated.
- 2026-12-03 — plan review — **ADMIN is not a data super-user:** manages branches/users/roles/plans; customer/operational data needs a branch grant (least privilege).
- 2026-12-03 — plan review — Draft artefacts created ahead of coding: SQL migrations (validated on PostgreSQL 17), OpenAPI 3.1 baseline (Redocly-linted), diagrams with PNG/PDF exports, docs 01–09 (trimmed on 2026-12-03 to 8 diagrams, docs 01–07, 25 tables). Code must match them or change them deliberately.
- 2026-12-03 — plan review — **Migrations use plain sequential versions `V1`…`V9` in a single `db/migration` folder** (shared database, solo project): simpler than timestamps; module ownership is shown in the file name; next number = highest + 1.
- 2026-12-03 — scope — **Implementation cut to Option B only, 5 phases** (the PDF asks for a small working implementation of one workflow, not boilerplate). Built: foundation, identity/branch scope/audit/idempotency, installation jobs, completion/offline sync/evidence, field UI + deployment. Design only: catalog, subscription CRUD, activation/override, billing, callbacks, support, notifications, RabbitMQ. Customers/services/plans come from dev seed data; `customer` and `subscription` exist as read-only lookups. All migrations `V1`–`V10` are still applied (schema is a deliverable). The README must show an Implemented-vs-Designed table.
- 2026-12-03 — scope — **Design package trimmed to what the assignment needs:** migrations `V1`–`V9` (25 tables; dropped support tables, the provider-event inbox and invoice lines, plus the `SUPPORT_AGENT` role and ticket permissions); 8 diagrams; docs 01–07 (dropped the API guide and the plan review; the OpenAPI file carries the examples); OpenAPI 46 operations with `x-implementation: design-only` on unbuilt modules (dropped tickets and plan management). Duplicate provider callbacks are stopped by the unique `(provider, provider_event_id)` on `billing_payment`.
- 2026-12-03 — scope — **Audit scope cut to the implemented workflow:** installation job create/assign/reassign/reschedule/cancel and completion applied/parked/approved/rejected. Login events and all design-only modules are not audited in the submission build (the `audit_record` table and port are generic, so they can be added later). The PDF only requires `audit_record` in the ER diagram and an explanation of audit history.
- 2026-12-04 — phase 01 — **No Gradle version catalog:** dependencies and versions live only in `build.gradle` (single small project; fewer files). Versions are pinned explicitly in one block at the top, never `+`/`latest`.
- 2026-12-04 — phase 01 — **No Spring profiles:** one `application.yaml` driven by environment variables and a git-ignored `.env` (`.env.example` committed). Dev seed data (Phase 02) is switched by a property flag, not a profile.
- 2026-12-04 — phase 01 — **Real versions:** Spring Boot 4.2.0, Gradle 9.9.3, Spring Modulith 2.2.0, ArchUnit 1.5.1, Spotless 8.12.0 with google-java-format 2.0.0 (needed on JDK 25), Checkstyle 14.5.0. Base package `com.prashant.field_service_platform`.
- 2026-12-04 — phase 01 — **KISS:** one `package-info.java` per module (no sub-package ones); no shared `BaseEntity`, each entity declares its own id/version/timestamps (decide again when the second entity is written). `spring-boot-starter-security` and springdoc are added in the phases that need them.
- 2026-12-04 — phase 01 — **MinIO deferred to Phase 04:** the official `minio/minio` image is no longer pullable from Docker Hub/Quay. Pick the object-store image (e.g. a maintained MinIO build, SeaweedFS or Garage) when evidence upload is built.
- 2026-12-04 — phase 01 — **Windows test note:** Testcontainers crashed on a quoted entry in the machine `PATH`; `build.gradle` strips quotes from `PATH` for the test JVM only.
- 2026-12-04 — frontend F1 — **Same-origin API calls:** the dev server and nginx proxy `/api` and `/actuator` to the backend (`BACKEND_PORT` in `.env`), so there is no CORS config and no `VITE_API_URL`; a phone on the LAN only needs the frontend address. Lint is oxlint (Vite template default) instead of ESLint; React Router and TanStack Query wait for F2.
- 2026-12-04 — phase 02 — **Admin may also be a branch manager:** one person can hold `ADMIN` plus a branch role (small company). Self-granting is allowed; `created_by` on the grant is the trace. Accepted risk: a lone admin could grant themselves every branch. No `SUPER_ADMIN` now; role/permission editing by a super admin is a later extension.
- 2026-12-04 — phase 02 — **Permissions are read from the database per request**, not carried in the JWT, so role changes and disabled accounts apply at once. Branch access for a permission = branches where the user's role has that permission.
- 2026-12-04 — phase 02 — **bcrypt** instead of Argon2id (Spring's Argon2 needs BouncyCastle; not worth a dependency now). Logout revokes all of the user's refresh tokens. Login rate limiting (429) is designed, lockout (423) is built.
- 2026-12-04 — phase 02 — **Idempotency** compares the SHA-256 of the raw request body and expires keys after 24 hours (cleanup job is later). Replays keep the stored status and JSON body.
- 2026-12-04 — phase 02 — **Dev seed data** is inserted by a runner only when `DEV_SEED_ENABLED=true` (no Spring profile). Demo accounts are listed in the README.
- 2026-12-04 — phase 03 — **Illegal job status move = `409 ILLEGAL_JOB_TRANSITION`** (state conflict), also blocked by the `V10` trigger. An engineer can be assigned only if they hold `installation:complete` in the job's branch.
- 2026-12-04 — phase 03 — **Tombstones carry no address or engineer** (only id, number, status, version, `removed: true`), so a reassigned-away engineer learns nothing more about the job. The engineer pull's `serverTime` is 5 seconds behind the real clock so changes committed during a pull are not missed.
- 2026-12-04 — frontend F3 — **Office pickers:** two read-only lookups in the installation module (`GET /installation-lookups/pending-services`, `GET /installation-lookups/engineers?branchId=`), both `installation:manage`, so create-job and assign use dropdowns instead of raw IDs. The services lookup marks `hasJob` (a service with a non-cancelled job) rather than hiding it, so paging stays correct. The engineers list is capped at 200 and a branch the caller cannot manage is 404. Read-only staff get no engineer filter (names come from the manage-only lookup).
- 2026-12-04 — frontend F3 — **Job history not shown (open):** the Phase 03 API returns no assignment/audit history, so job detail shows current facts only. Jobs list has no branch filter (it is already limited to the caller's branches; the branch is shown as a column). Review queue waits for backend Phase 04.
- 2026-12-04 — phase 04 — **Evidence store is S3-compatible and behind the `FileStorage` port in `shared`.** The adapter uses the AWS SDK v2 S3 client (path-style) against RustFS 1.0.7 locally (the `minio/minio` image is not pullable); any S3 store works by changing `STORAGE_*`. The app will not start without `STORAGE_ACCESS_KEY`/`STORAGE_SECRET_KEY`. Signed links cover the host, so `STORAGE_PUBLIC_ENDPOINT` must be an address the browser can reach (the frontend will proxy it same-origin, so no CORS config).
- 2026-12-04 — phase 04 — **One job row lock decides completion, not `INSERT ... ON CONFLICT`:** the transaction locks the job first, then looks for `(job_id, sync_id)`. Concurrent duplicates serialise and the second replays the first's stored result; `uq_submission_one_effective` and `uq_submission_job_sync` remain as the database backstop. The `409` for a parked submission is returned after the transaction commits, so the stored work is never rolled back with it.
- 2026-12-04 — phase 04 — **`V11` adds `request_hash`** (SHA-256 of the request body) to completion submissions so the same `sync_id` with a different body is `409 SYNC_ID_REUSED` while an identical retry replays. Request devices are normalised (serial upper-case, MAC lower-case) before hashing and validation.
- 2026-12-04 — phase 04 — **Strict conflict rule kept (Q4 interim):** any change since `base_version`, a different assignee, a cancelled or an already-completed job parks the submission with a reason. An engineer who held the job at any time may still submit for it (the work is kept); anyone else gets 404. Approving a parked submission applies it as recorded even if the job was reassigned meanwhile.
- 2026-12-04 — phase 04 — **Status codes:** completion `201` applied, `200` replay of an applied one, `409 COMPLETION_NEEDS_REVIEW` when parked (a retry gets the same `409`); evidence registration is always `200` (idempotent register); batch is always `207` with per-item statuses. Evidence confirmation needs the device's SHA-256; a file is confirmed only if size, content type and hash match, and only confirmed files can be attached.
- 2026-12-04 — frontend F3 — **Review queue** at `/office/reviews` (nav link and a link on the jobs page, only for `installation:review`): cards with the reason, devices, materials and evidence links, approve / reject with an optional note. Evidence links are the short-lived signed URLs from the API and open in a new tab; they work only where `STORAGE_PUBLIC_ENDPOINT` is reachable by the browser (same-origin proxy comes with F4). The card shows the job as a link (the API returns the job id, not the job number).
- 2026-12-04 — frontend F4 — **Session persists in IndexedDB until sign-out** (tokens and profile), so the field app reopens offline after a reload; this replaces the F2 rule "tokens in memory only". The saved profile is refreshed from `/me` when online. The trade-off: tokens sit in browser storage (not `localStorage`, same origin only); signing out deletes them but leaves queued completions on the device so unsent work is not lost.
- 2026-12-04 — frontend F4 — **Sync rules:** one item at a time, oldest first; the `syncId`, `baseVersion` and `completedAtClient` are fixed when the form is saved and every retry sends the same body. No signal or a 401 puts the item back to *Saved on device* and stops the run; 5xx/429 and photo-integrity 422s are *Failed* and retried on the next sync; a refused request is *Failed* for good and the engineer discards it; `409 COMPLETION_NEEDS_REVIEW` is *Needs review*. Photos are uploaded, hashed and confirmed before the completion is sent, and each is registered by the same `clientFileId` so a retry never uploads twice.
- 2026-12-04 — frontend F4 — **Form fields:** devices, materials, notes and photos only (the backend has no checklist or meter reading). Validation mirrors the server rules so mistakes are caught on site.
- 2026-12-04 — frontend F4 — **Hand-written service worker, no `vite-plugin-pwa`:** about 50 lines caching the app shell (the built page's own file list is read at install), network-first for the page so a new build is picked up, `ignoreVary` for module scripts. API calls are never cached (data lives in IndexedDB). Registered in production builds only.
- 2026-12-04 — frontend F4 — **Photo uploads go through the app's own origin:** the browser `PUT`s to `/<bucket>/...` and the Vite server / nginx forwards it to storage with the Host the signed link was made for (`STORAGE_PUBLIC_HOST`), so storage needs no CORS. Review-queue evidence links still open the signed storage URL directly, so they need `STORAGE_PUBLIC_ENDPOINT` reachable from the browser. Open: the Online/Offline label follows `navigator.onLine`, so a down server on a connected device still reads Online.
- 2026-12-04 — phase 05 — **Field UI is the React frontend, not a page in this repo.** The plain-HTML page in the original phase plan was replaced by `../frontend` (F1–F4), so Phase 05 builds no UI. Compose here runs PostgreSQL, RustFS and the app; the frontend has its own compose file.
- 2026-12-04 — phase 05 — **springdoc added, OpenAPI reconciled by a test.** `springdoc-openapi-starter-webmvc-ui` 3.2.1 serves `/v3/api-docs` and `/swagger-ui.html` (public, they hold no data). `OpenApiConsistencyTest` compares the live routes with `docs/api/openapi.yaml`: every served route must be documented, and every documented route that is not built must carry `x-implementation: design-only`. The committed file stays the example-rich contract.
- 2026-12-04 — phase 05 — **Trivy on the built image in CI, plus Dependabot.** Fails on fixable HIGH/CRITICAL findings (`--ignore-unfixed`). The first run found nine HIGH Alpine package findings (BusyBox, OpenSSL); `apk upgrade --no-cache` in the runtime stage cleared them. Dependabot covers Gradle, Actions and Docker weekly.
- 2026-12-04 — phase 05 — **Query-plan check found a real sequential scan.** On 30,000 jobs the engineer's incremental pull (`updatedSince`) scanned the whole table because PostgreSQL cannot use an index for an `OR` containing `IN (subquery)`. The "taken away" job ids are now read first (`JobAssignmentRepository.findJobIdsUnassignedSince`) and passed as a list, giving two index lookups (7 ms → 0.1 ms). `QueryPlanTest` keeps the four hot queries on their indexes; the seed rolls back with the test and skips FK checks for speed.
- 2026-12-04 — phase 05 — **Demo script needs a fresh database.** `scripts/demo.ps1` creates jobs from two free North services, so it runs once per `docker compose down -v`. It simulates "offline" by sending the queued submission late, which is what the app does after reconnecting.
- 2026-12-04 — frontend F5 — **One Playwright test against the full compose stack, in the installed Chrome.** `channel: 'chrome'` avoids downloading a browser; the test needs the production build (service worker), so it targets `docker-compose.full.yml`, not the dev server. It covers the offline scenario and an axe-core check of the main screens. It is not in frontend CI because CI would need the backend repo and its stack; it is run by hand before a demo.
- 2026-12-04 — frontend F5 — **`docker-compose.full.yml` includes the backend compose file** (with its `.env`) and adds the frontend, so one command runs database, storage, backend and UI; the two existing compose files are unchanged.
- 2026-12-04 — frontend F5 — **Phone over LAN is partial by design:** service workers need `localhost` or HTTPS, so over `http://<laptop>` the offline queue works but the installable shell does not. Documented, not worked around.
- 2026-12-04 — frontend UI refresh — **Decided with the author by Q&A:** clean modern SaaS look, teal brand colour, Tailwind CSS v4 (user's choice over hand-written CSS), Inter bundled, both surfaces restyled, behaviour and routes kept. Office: left sidebar (top bar on phones). Field: top bar, sticky online/offline banner and a bottom tab bar (My jobs, Sync).
- 2026-12-04 — frontend UI refresh — **Field "Sync" tab is a new route (`/field/sync`):** the completions waiting on the device moved there from the jobs list, and saving a completion now lands on it (so the engineer sees "Saved on device"). The tab shows a count of items not yet synced. Status pills (job and sync states) are colour-coded, with the status text unchanged.
- 2026-12-04 — frontend UI refresh — **Shared look lives in `src/index.css`** (base element styles plus a handful of classes: `btn`, `card`, `badge-*`, `empty`, `error-notice`). Tailwind v4 cannot `@apply` a custom class inside another, so shared pieces repeat the few utilities they need. A flaky field test (button disabled while the first sync finishes; list refreshed after the notice) was fixed in the test, not the app.
