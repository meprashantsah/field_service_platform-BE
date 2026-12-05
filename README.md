# Subscription & Field-Service Platform — Backend

Backend for a multi-branch company that sells subscription services (e.g. broadband), installs them with field engineers, collects payments and activates the service. The assignment asks for **one** workflow in depth: this repository implements **Option B, installation completion with offline sync**, on top of login, branch scoping, audit and idempotency. Everything else (customers, plans, billing, activation, support, RabbitMQ) is **designed only**: documents, diagrams, SQL schema and API specification. A field web app (React, offline-capable) lives in the sibling [`../frontend`](../frontend/README.md) folder.

> **Status:** Phases 01–05 done. `./gradlew clean build` is green (compile, lint, 173 tests on real PostgreSQL and S3-compatible storage, Modulith and ArchUnit checks). The scripted demo passes against a fresh `docker compose up`. See [Implemented vs designed](#implemented-vs-designed) for exactly what is real.

## Where to find each deliverable

| Assignment deliverable | Location |
|---|---|
| Solution design, assumptions, modular-monolith decision, main workflow | [`docs/01-solution-design.md`](docs/01-solution-design.md) |
| Six key edge cases — rules, how API/DB prevent mistakes, open business decisions | [`docs/02-edge-cases.md`](docs/02-edge-cases.md) |
| Architecture diagram, ER diagram, workflow / sequence / state diagrams (editable source + PNG/PDF exports) | [`docs/diagrams/`](docs/diagrams/README.md) |
| REST API specification: documented in `*Api` interfaces next to the controllers, exported to OpenAPI (a test keeps the file in sync); designed-but-unbuilt operations are in [`planned-apis.md`](docs/api/planned-apis.md) | [`docs/api/openapi.yaml`](docs/api/openapi.yaml), live at `/swagger-ui.html` |
| Database design + SQL migrations (PK/FK/constraints/indexes) | [`docs/03-database.md`](docs/03-database.md), [`src/main/resources/db/migration/`](src/main/resources/db/migration) |
| Authentication, permissions, sensitive data, audit, test strategy | [`docs/04-security-and-quality.md`](docs/04-security-and-quality.md) |
| Dockerfile / Compose / CI (the real files, with a vulnerability scan) | [`docs/05-deployment-and-ci.md`](docs/05-deployment-and-ci.md), [`Dockerfile`](Dockerfile), [`docker-compose.yml`](docker-compose.yml), [`.github/workflows/ci.yml`](.github/workflows/ci.yml) |
| Three performance/reliability risks + monitoring (with query plans on 30,000 jobs) | [`docs/06-risks-and-monitoring.md`](docs/06-risks-and-monitoring.md) |
| Offline sync protocol for the field app | [`docs/07-offline-sync-protocol.md`](docs/07-offline-sync-protocol.md) |
| Demo guide and scripted run | [`docs/demo.md`](docs/demo.md), [`scripts/demo.ps1`](scripts/demo.ps1) |
| Development plan, decisions, open questions | [`development-phase/`](development-phase/README.md) |
| Engineering standards used by humans and AI tools | [`CLAUDE.md`](CLAUDE.md) |

## Solution at a glance

- **Architecture:** modular monolith — one Spring Boot deployable, one PostgreSQL database, strict module boundaries (`identity`, `branch`, `customer`, `catalog`, `subscription`, `installation`, `billing`, `support`, `notification`, `audit`, plus a tiny `shared` kernel) enforced by Spring Modulith + ArchUnit. Modules talk through facades and domain events; each owns its tables and migrations. A transactional outbox prepares the later move to RabbitMQ.
- **Core workflow:** register customer → create service on an immutable plan version → installation job → engineer completes (online or offline) → payment recorded and allocated → **activation gate** (installation + payment, or an approved, audited override) → service `ACTIVE`.
- **Stack:** Java 25, Spring Boot 4.2.0 (Hibernate 7.4, Spring Modulith 2.2.0), Gradle (Groovy), Lombok, PostgreSQL 17, Flyway 12.11, stateless JWT, springdoc 3.2.1, AWS SDK 2.59 for S3-compatible storage (RustFS 1.0.7 locally), Testcontainers 2.0, ArchUnit 1.5. Versions are pinned in `build.gradle`.
- **Implementation target (Option B only):** installation completion with offline sync, conflict handling and evidence upload, on top of login, branch scoping, audit and idempotency. Billing, activation, plan management, support and RabbitMQ are **designed but not built**; the payment-callback and activation-gate designs are documented and reflected in the schema.

### Implemented vs designed

| Area | Status |
|---|---|
| Foundation, login and refresh tokens, roles and branch scoping (404), audit trail, idempotency keys | **Built and tested** |
| Installation jobs (create, assign, reschedule, cancel), engineer job list with tombstones, office lookups | **Built and tested** |
| Completion with devices, materials and evidence; `sync_id` + base version; conflict → review → resolve; batch sync; photo upload through signed URLs | **Built and tested** |
| Field web app: offline queue, sync states, installable PWA; office panel with the review queue | **Built** in the [frontend](../frontend/README.md) (Vitest tests; the offline flow was tried live in a browser, not on a real phone) |
| Customers and services | **Built and tested:** register a customer with an address, add more addresses, sell a plan at an address (terms copied from the plan version), search customers. Editing them and the service lifecycle are design only |
| Plans: the list of plans for sale, and the admin creating plans and publishing new versions | **Built and tested** |
| Activation gate and overrides, billing, payment callbacks, support, notifications, RabbitMQ | **Design only** (docs, diagrams, [planned API](docs/api/planned-apis.md), SQL schema) |

All migrations `V1`–`V9` are applied, so the whole schema exists; tables of unbuilt modules are simply unused. `docs/api/openapi.yaml` is exported from the `*Api` interfaces and checked by a test.

## Run it

Copy `.env.example` to `.env` and set `JWT_SECRET` (at least 32 random characters) and the two `STORAGE_*` keys (any values; the app and storage share them).

```powershell
docker compose up -d --build    # PostgreSQL + RustFS (photo storage) + app, with demo data
```

The API is then on `http://localhost:<SERVER_PORT>` (8080 by default). Swagger UI: `/swagger-ui.html`; health: `/actuator/health`. Start the field app from `../frontend` (see its README). For a developer loop run `docker compose up -d postgres storage` and `./gradlew bootRun` (IntelliJ: put the `.env` values in the run configuration).

```powershell
./gradlew clean build           # compile, lint, tests, architecture checks (Docker needed for Testcontainers)
./gradlew spotlessApply         # auto-format
./scripts/demo.ps1              # the four demo scenarios, checked (see docs/demo.md)
```

Evidence goes to an S3-compatible store. `STORAGE_PUBLIC_ENDPOINT` is the address the *browser* uses in signed upload links (default `http://localhost:9000`); `STORAGE_ENDPOINT` is the one the app uses. To use real S3, change the `STORAGE_*` values.

### Demo accounts
Every account uses the password `Demo@1234` (local demo data only, loaded when `DEV_SEED_ENABLED=true`; `DEV_SEED_EXTRA=true` adds more plans, customers in every service state and jobs in every job state).

| Account | Role | Branches |
|---|---|---|
| `admin@example.test` | ADMIN (users and roles, audit log; no customer data). Signs in to the **Users** and **Audit log** screens | North, South |
| `manager.north@example.test` | BRANCH_MANAGER | North |
| `manager.south@example.test` | BRANCH_MANAGER | South |
| `office.north@example.test` | OFFICE_STAFF | North |
| `engineer1@example.test` | FIELD_ENGINEER | North |
| `engineer2@example.test`, `engineer3@example.test` | FIELD_ENGINEER | South |

Log in with `POST /api/v1/auth/login`, send the token as `Authorization: Bearer <token>`, and see your grants at `GET /api/v1/me`.

## Demo
Four scenarios, all on one laptop (works with Wi-Fi off): complete a job with DevTools **Offline** and watch it sync after reconnecting; send the same submission again and get the original result; the office cancels a job while the engineer is offline, so the submission lands in review and the office resolves it; another branch's ID gives 404. Click-through steps and the scripted version are in [`docs/demo.md`](docs/demo.md).

## Main assumptions
(complete list: [01 section 1](docs/01-solution-design.md) and the assumption log in `development-phase/00-requirements-and-decisions.md`)

- Staff-operated system; customers do not log in. A record belongs to exactly one branch; staff may hold grants in several.
- Plans are versioned; a service snapshots the terms it was sold under and keeps them until a change is approved.
- Activation needs installation **and** payment unless an approved override exists (requester ≠ approver).
- No real payment provider; payments are recorded manually. Automated tests never depend on external services.

## Key trade-offs

| Decision | Benefit | Cost |
|---|---|---|
| Modular monolith instead of microservices | one transaction for money/state changes, simple deploy and demo, boundaries still enforced and extractable | scaling is per-application, discipline needed (tests enforce it) |
| Constraints in the database (partial unique indexes, composite branch FKs, triggers) | invariants hold even if app code has a bug or races | more SQL to maintain; DB-level cross-module FKs coupled at schema level (documented exception) |
| Strict offline conflict rule (any change → review) | nothing is silently applied or lost | some harmless submissions need a human look (Q4) |
| One job-row lock decides a completion (not `INSERT ... ON CONFLICT`) | concurrent duplicates line up and the second replays the first's stored result | a job's completions are serialised (fine: one per job matters) |
| Thin billing | effort goes into the offline/consistency showcase | no provider integration, refunds or invoicing cycles |
| Hand-written mappers, no MapStruct | explicit, easy to debug | more boilerplate (can be added later) |

## Known limitations
- Most modules are design only (see Implemented vs designed). Customer self-service, a real payment gateway, inventory/equipment recovery, notification delivery and multi-currency invoicing are out of scope.
- An administrator can create staff, give and remove roles and disable accounts (`/api/v1/users`, screens under **Users**), but cannot edit what a role may do (the permission matrix is fixed by migration `V3`). There is no forced password change at first login and no self-service password change yet.
- The strict conflict rule sends any change since the engineer's version to manual review (Q4), including harmless ones.
- Swagger UI and `/v3/api-docs` are public (they show the API shape, no data); restrict them at the proxy in production. Signed photo links last 15 minutes and `STORAGE_PUBLIC_ENDPOINT` must be reachable by the browser.
- The query-plan check ran on 30,000 jobs, not 100,000, and covers the installation queries only (see `docs/06`).
- Verified by tests, the scripted demo and a live browser run; **not** tried on a real phone, and the PWA install prompt was not checked.
- The Draw.io files were generated by script and not opened in the Draw.io editor.

## Next improvements
The items in `development-phase/later-extensions.md`: customer, plan and subscription APIs, the activation gate, billing with a payment-provider adapter and simulator, RabbitMQ behind the outbox, forced password change at first login; then relaxed auto-resolution of harmless conflicts, a 100k-row load check, partitioning of the audit table, and a customer portal.

## Open questions (interim approach in brackets)
Q1 payment rule for activation [full first invoice paid] · Q2 override rules [two people, scoped, expiry] · Q3 plan change for existing subscribers [next cycle, manager approval] · Q4 offline conflicts [manual review] · Q5 cross-branch work [one owner branch, multi-branch staff grants] · Q6 over/under/late payments [oldest first, credit] · Q7 cancel/reschedule rules [until completed] · Q8 self-service & payment provider [staff-only, none] · Q9 permission matrix [seeded matrix, review before submission]. Details in [`development-phase/00-requirements-and-decisions.md`](development-phase/00-requirements-and-decisions.md).

## AI tool usage
- **Tool:** Claude Code (Anthropic), in local sessions on the author's laptop.
- **Used for:** the engineering-standards file and phase plan, the design documents, SQL migrations, OpenAPI specification and diagrams (Draw.io XML and Mermaid generated by script); the application code and tests of Phases 01–05; the React field app in `../frontend`; the Dockerfile, Compose file, CI workflow and demo script.
- **Verified by running things:** the full test suite against real PostgreSQL and an S3-compatible store (including multi-threaded duplicate submissions); Modulith and ArchUnit checks; the migrations on an empty database; the OpenAPI file against the live routes; query plans on 30,000 jobs (this found and fixed a sequential scan in the engineer's incremental pull); a Trivy scan of the image (this found nine OS-package findings, fixed by `apk upgrade`); the scripted demo against a fresh `docker compose up`; and the offline flow in a real browser.
- **Not verified:** a real phone, the PWA install prompt, a 100k-row dataset, and the Draw.io files in the Draw.io editor.
- The author reviews and must be able to explain and defend every part; the decisions and their reasons are in the assumption log of `development-phase/00-requirements-and-decisions.md`.

## Repository layout
```
backend/
├── CLAUDE.md                     engineering standards (how code is written)
├── README.md                     this file
├── Dockerfile, docker-compose.yml, .env.example, .github/   deployment and CI
├── scripts/demo.ps1              scripted demo with checks
├── development-phase/            phases, decisions, open questions, assumption log
├── docs/                         design docs 01–07, demo.md, api/openapi.yaml, diagrams/ (+ exports/)
└── src/
    ├── main/java/.../            modules: identity, branch, customer, catalog, subscription, installation, audit, devseed + shared kernel
    ├── main/resources/db/migration/   Flyway migrations V1–V9
    └── test/                     unit, API, architecture, migration, OpenAPI and query-plan tests
```
