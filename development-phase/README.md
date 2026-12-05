# Development phases (short plan)

How the backend is built, one phase at a time. Engineering standards: `../CLAUDE.md`. Requirements, domain rules and open questions: `00-requirements-and-decisions.md`.

## Scope decision (2026-12-03)
The assignment asks for **one** end-to-end workflow in a *small, working* implementation, not an enterprise platform. So we **implement only Option B (installation completion + offline sync)** in depth and keep everything else as **design** (docs, diagrams, OpenAPI, SQL schema). The full 13-phase plan was cut down to 5.

## Phase list

| # | Phase | Delivers | Status |
|---|---|---|---|
| 01 | [Foundation](phase-01-foundation.md) | Skeleton, Flyway `V1`–`V9`, Docker Compose, CI, module checks, error model | Done |
| 02 | [Identity, branch scope & audit](phase-02-identity-branch-audit.md) | Login, roles, branch scoping (404), audit, idempotency, dev seed data | Done |
| 03 | [Installation core](phase-03-installation-core.md) | Jobs: create / assign / reschedule / cancel, engineer job list with tombstones | Done |
| 04 | [Completion & offline sync](phase-04-offline-completion-sync.md) | `sync_id` + version, devices/materials, evidence, conflict → review → resolve | Done |
| 05 | [Field UI, deployment & final docs](phase-05-ui-deploy-docs.md) | Field UI (React frontend), Dockerfile, CI, README, demo | Done |
| – | [Later extensions](later-extensions.md) | Billing, activation, catalog/customer APIs, support, RabbitMQ — **not built** | Out of scope |

Update **Status** as work progresses (`Not started` → `In progress` → `Done`).

## What is built vs designed

| Area | Built (code + tests) | Designed only (docs, diagrams, OpenAPI, SQL) |
|---|---|---|
| Foundation, identity, branch scope, audit, idempotency | ✅ | |
| Installation jobs, completion, offline sync, conflicts, evidence | ✅ | |
| Customer, subscription (+ terms snapshot) | register customer + address, add address, search, sell a plan (terms copied), lookups | editing, terms changes, activation gate, overrides |
| Plans / catalog | list of plans for sale; admin creates plans, saves drafts and publishes versions | retiring plans or versions |
| Billing / payments / provider callbacks | | invoices, idempotent payments, provider-event dedupe |
| Notifications | | event-driven email/SMS |
| RabbitMQ | | outbox relay, consumers |

All nine migrations (`V1`–`V9`) are applied, so the full schema exists; unbuilt tables are simply unused. Anything not built must be described as **design** in the README — never as implemented.

## Rules for every phase
1. One phase at a time; read the phase file, confirm scope, then build. Don't pull in later scope.
2. Each phase ends **green**: `./gradlew clean build` (compile, lint, tests, Modulith/ArchUnit).
3. Keep docs honest: when code differs from `docs/` or `openapi.yaml`, change one of them in the same phase.
4. Open questions go to the Assumption log with an interim approach; ask before building on a risky guess.
5. The phase's **Definition of done** is the exit gate.
6. Smallest correct implementation; no boilerplate for unbuilt features.

## Phase file template
Goal · Depends on · In scope · Out of scope · Tests required · Definition of done.
