# Subscription & Field-Service Platform — Backend

Backend for a multi-branch company that sells subscription services (e.g. broadband), installs them with field engineers, collects payments and activates the service. This repository currently contains the **complete design package** (documents, diagrams, SQL schema, API specification). The **implementation is built phase by phase** afterwards, see [`development-phase/`](development-phase/README.md).

> **Status:** design complete and validated (SQL applied and tested on PostgreSQL 17, OpenAPI linted, diagrams rendered). No application code yet — Phase 01 (project skeleton) is next. **Scope:** only Option B (installation completion + offline sync) is implemented, in 5 short phases; everything else is design only (see the table below).

## Where to find each deliverable

| Assignment deliverable | Location |
|---|---|
| Solution design, assumptions, modular-monolith decision, main workflow | [`docs/01-solution-design.md`](docs/01-solution-design.md) |
| Six key edge cases — rules, how API/DB prevent mistakes, open business decisions | [`docs/02-edge-cases.md`](docs/02-edge-cases.md) |
| Architecture diagram, ER diagram, workflow / sequence / state diagrams (editable source + PNG/PDF exports) | [`docs/diagrams/`](docs/diagrams/README.md) |
| REST API specification (OpenAPI 3.1, with request/response examples) | [`docs/api/openapi.yaml`](docs/api/openapi.yaml) |
| Database design + SQL migrations (PK/FK/constraints/indexes) | [`docs/03-database.md`](docs/03-database.md), [`src/main/resources/db/migration/`](src/main/resources/db/migration) |
| Authentication, permissions, sensitive data, audit, test strategy | [`docs/04-security-and-quality.md`](docs/04-security-and-quality.md) |
| Dockerfile / Compose / CI outline | [`docs/05-deployment-and-ci.md`](docs/05-deployment-and-ci.md) |
| Three performance/reliability risks + monitoring | [`docs/06-risks-and-monitoring.md`](docs/06-risks-and-monitoring.md) |
| Offline sync protocol for the field app | [`docs/07-offline-sync-protocol.md`](docs/07-offline-sync-protocol.md) |
| Development plan, decisions, open questions | [`development-phase/`](development-phase/README.md) |
| Engineering standards used by humans and AI tools | [`CLAUDE.md`](CLAUDE.md) |

## Solution at a glance

- **Architecture:** modular monolith — one Spring Boot deployable, one PostgreSQL database, strict module boundaries (`identity`, `branch`, `customer`, `catalog`, `subscription`, `installation`, `billing`, `support`, `notification`, `audit`, plus a tiny `shared` kernel) enforced by Spring Modulith + ArchUnit. Modules talk through facades and domain events; each owns its tables and migrations. A transactional outbox prepares the later move to RabbitMQ.
- **Core workflow:** register customer → create service on an immutable plan version → installation job → engineer completes (online or offline) → payment recorded and allocated → **activation gate** (installation + payment, or an approved, audited override) → service `ACTIVE`.
- **Stack (decided):** Java 25, Spring Boot 4.2, Gradle (Groovy), Lombok, PostgreSQL 16+, Flyway, JWT, S3-compatible object storage (RustFS locally), Testcontainers.
- **Implementation target (Option B only):** installation completion with offline sync, conflict handling and evidence upload, on top of login, branch scoping, audit and idempotency. Billing, activation, plans, support and RabbitMQ are **designed but not built**; the payment-callback and activation-gate designs are documented and reflected in the schema.

### Implemented vs designed

| Area | Status |
|---|---|
| Foundation, identity, branch scoping (404), audit, idempotency | Built (planned: Phases 01–02) |
| Installation jobs, completion, offline sync, conflicts, evidence, field UI | Built (planned: Phases 03–05) |
| Customers / services | Seeded data with read-only lookups; CRUD is design only |
| Plans, activation gate and overrides, billing, payment callbacks, support, RabbitMQ | **Design only** (docs, diagrams, OpenAPI, SQL schema) |

All migrations `V1`–`V11` are applied (`V10` is the job status guard trigger, `V11` adds the request fingerprint to completion submissions), so the whole schema exists; unbuilt tables are unused. Update this table as phases are completed.

## Main assumptions
(complete list: [01 §1](docs/01-solution-design.md) and the assumption log in `development-phase/00-requirements-and-decisions.md`)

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
| Thin billing | effort goes into the offline/consistency showcase | no provider integration, refunds or invoicing cycles |
| Hand-written mappers, no MapStruct | explicit, easy to debug | more boilerplate (can be added later) |

## Known limitations
No application code yet. Most modules are design only (see Implemented vs designed); customer self-service, real payment gateway, inventory/equipment recovery, notifications delivery channels beyond in-app/email stubs, and multi-currency invoicing are out of scope. Dependency versions (Java 25 / Spring Boot 4.1 / Lombok) must be verified when Phase 01 starts. The OpenAPI file is a design baseline and will be reconciled with springdoc output in Phase 05 (design-only operations marked).

## Next improvements
Build Phases 01–05 (see `development-phase/`); then the items in `development-phase/later-extensions.md` (customer/plan/subscription APIs, activation gate, billing, RabbitMQ), a payment-provider adapter with simulator, relaxed auto-resolution of harmless conflicts, partitioning of the audit table, and a customer portal.

## Open questions (interim approach in brackets)
Q1 payment rule for activation [full first invoice paid] · Q2 override rules [two people, scoped, expiry] · Q3 plan change for existing subscribers [next cycle, manager approval] · Q4 offline conflicts [manual review] · Q5 cross-branch work [one owner branch, multi-branch staff grants] · Q6 over/under/late payments [oldest first, credit] · Q7 cancel/reschedule rules [until completed] · Q8 self-service & payment provider [staff-only, none] · Q9 permission matrix [seeded matrix, review before submission]. Details in [`development-phase/00-requirements-and-decisions.md`](development-phase/00-requirements-and-decisions.md).

## Running the project
Copy `.env.example` to `.env` first and set `JWT_SECRET` (at least 32 random characters). `DEV_SEED_ENABLED=true` loads the demo data below on startup (safe to repeat; it skips if the data exists).

```powershell
docker compose up -d      # PostgreSQL + RustFS (evidence storage) + app
./gradlew bootRun         # run locally (IntelliJ: add the .env values to the run configuration)
./gradlew clean build     # compile, lint, tests (Docker required for Testcontainers)
```

Evidence files go to an S3-compatible store (RustFS in `docker-compose.yml`, port 9000). Set `STORAGE_ACCESS_KEY` and `STORAGE_SECRET_KEY` in `.env`: the app will not start without them, and the storage container uses the same pair. `STORAGE_PUBLIC_ENDPOINT` is the address the *browser* uses for signed upload links (default `http://localhost:9000`); `STORAGE_ENDPOINT` is the one the app uses.

### Demo accounts
Every account uses the password `Demo@1234` (local demo data only).

| Account | Role | Branches |
|---|---|---|
| `admin@example.test` | ADMIN (users, plans, audit; no customer data) | North, South |
| `manager.north@example.test` | BRANCH_MANAGER | North |
| `manager.south@example.test` | BRANCH_MANAGER | South |
| `office.north@example.test` | OFFICE_STAFF | North |
| `engineer1@example.test` | FIELD_ENGINEER | North, South |
| `engineer2@example.test` | FIELD_ENGINEER | South |

Log in with `POST /api/v1/auth/login`, send the token as `Authorization: Bearer <token>`, and see your grants at `GET /api/v1/me`.

## Demo plan
Everything runs on the presenter's laptop (works with Wi-Fi off). Main demo: field web page in browser mobile-emulation, complete a job with DevTools **Offline** enabled, reconnect and watch it sync; then show a repeated submission and an office-cancelled job landing in review. Backup: scripted API run. Details: [Phase 05](development-phase/phase-05-ui-deploy-docs.md).

## AI tool usage
- **Tool:** Claude Code (Anthropic) in a local session.
- **Used for:** drafting the engineering-standards file and phase plan, the design documents, the SQL migrations, the OpenAPI specification, and the diagram sources/exports (Draw.io XML and Mermaid generated by script).
- **Verification performed by running things:** migrations applied on a throwaway PostgreSQL 17 with 33 behavioural checks (immutability triggers, branch-guard FKs, duplicate-payment/completion constraints, four-eyes rule, audit append-only); OpenAPI linted with Redocly; every diagram rendered and inspected.
- **Not yet verified:** no application code has been compiled or run; the Draw.io files were generated, not opened in the Draw.io editor.
- The author reviews and must be able to explain and defend every part; update this section as implementation proceeds.

## Repository layout
```
backend/
├── CLAUDE.md                     engineering standards (how code is written)
├── README.md                     this file
├── development-phase/            phases, decisions, open questions, assumption log
├── docs/                         design docs 01–07, api/openapi.yaml, diagrams/ (+ exports/)
└── src/main/resources/db/migration/   Flyway migrations V1–V11 (one per module, dependency order, then guards and fixes)
```
