# Later extensions (NOT part of the submission build)

These were in the original 13-phase plan and are now **design only**. The schema (`V4`–`V8`), OpenAPI, diagrams and docs already describe them; build them only after Phases 01–05 are done and only if wanted. Each is its own small phase.

| Extension | Module(s) | What it would add | Notes / design already available |
|---|---|---|---|
| Customer & address editing | `customer` | Edit customers and addresses (R1). Registering a customer, adding an address and listing/searching are built | `V4`, OpenAPI `PATCH /customers/{id}` |
| Plan retirement | `catalog` | Retiring a plan or an old version. Creating plans and publishing versions (R6) is built | `V5` incl. immutability trigger |
| Subscriptions | `subscription` | Terms-change records and the service lifecycle (suspend, resume, cancel). Selling a plan to a customer, with the terms snapshot, is built | `V6` |
| Activation gate + overrides | `subscription` | `ActivationPolicy` (chain of checks), four-eyes override, race-safe activation (R4) | `docs/diagrams/04-seq-activation-gate.mmd`, `V6` |
| Billing (thin) | `billing` | Invoice from terms snapshot, idempotent manual payments, allocation, `isPaymentSatisfied` | `V8`, `docs/02-edge-cases.md` |
| Provider callbacks | `billing` | HMAC check → payment keyed by event id → monotonic state → ack; fake provider + simulator (R2) | `V8` unique `(provider, provider_event_id)` on payments, `docs/diagrams/03-seq-payment-callback.mmd` |
| Support & notifications | `support`, `notification` | Tickets/comments (needs a new migration, permissions and API); event-driven email/SMS | none yet — dropped from the schema and OpenAPI on 2026-12-03 |
| RabbitMQ | `shared` + publishers | Outbox relay, idempotent consumers (dedupe by event id), DLQs | `CLAUDE.md` section 9; events already small immutable records |
| Password change for staff | `identity` + frontend | Staff are given a temporary password by an admin (built); still missing: forced change at first login and a way for users to change their own password. No public sign-up for staff; customer self sign-up belongs to a later customer portal | Admin user management is built (create, grant/revoke roles, disable/enable, all audited); `identity_user` would need a `must_change_password` flag |
| Super admin | `identity` | One account that can edit roles and their permissions (and, later, span organisations); today the permission matrix is fixed by migration `V3` | Decided 2026-12-04: ADMIN stays small and may also hold a branch role |
| Hardening at scale | all | 100k-row seed, load tests, metrics for the three risks, security review | `docs/06-risks-and-monitoring.md` |

Dependencies if built: activation needs installation (done) and billing; billing needs subscription; subscription needs catalog and customer. Keep the "one phase at a time, ends green" rule from `README.md`.
