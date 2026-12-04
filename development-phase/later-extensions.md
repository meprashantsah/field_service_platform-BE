# Later extensions (NOT part of the submission build)

These were in the original 13-phase plan and are now **design only**. The schema (`V4`–`V8`), OpenAPI, diagrams and docs already describe them; build them only after Phases 01–05 are done and only if wanted. Each is its own small phase.

| Extension | Module(s) | What it would add | Notes / design already available |
|---|---|---|---|
| Customer & address APIs | `customer` | Register/update customers and addresses (R1) | `V4`, OpenAPI `/customers`; replaces the seed |
| Plan catalog | `catalog` | Plans and immutable plan versions (R6) | `V5` incl. immutability trigger |
| Subscriptions | `subscription` | Create service on a plan version, terms snapshot, terms-change records, lifecycle | `V6` |
| Activation gate + overrides | `subscription` | `ActivationPolicy` (chain of checks), four-eyes override, race-safe activation (R4) | `docs/diagrams/04-seq-activation-gate.mmd`, `V6` |
| Billing (thin) | `billing` | Invoice from terms snapshot, idempotent manual payments, allocation, `isPaymentSatisfied` | `V8`, `docs/02-edge-cases.md` |
| Provider callbacks | `billing` | HMAC check → payment keyed by event id → monotonic state → ack; fake provider + simulator (R2) | `V8` unique `(provider, provider_event_id)` on payments, `docs/diagrams/03-seq-payment-callback.mmd` |
| Support & notifications | `support`, `notification` | Tickets/comments (needs a new migration, permissions and API); event-driven email/SMS | none yet — dropped from the schema and OpenAPI on 2026-12-03 |
| RabbitMQ | `shared` + publishers | Outbox relay, idempotent consumers (dedupe by event id), DLQs | `CLAUDE.md` §9; events already small immutable records |
| User management | `identity` + frontend admin screens | Admin creates and disables staff users (temporary password, forced change at first login), grants and revokes branch roles (audited), and users change their own password. No public sign-up for staff; customer self sign-up belongs to a later customer portal | Permission `user:manage` already exists on `ADMIN`; `identity_user_branch_grant.created_by` already records who granted a role; today users come only from the dev seed |
| Super admin | `identity` | One account that can edit roles and their permissions (and, later, span organisations); today the permission matrix is fixed by migration `V3` | Decided 2026-12-04: ADMIN stays small and may also hold a branch role |
| Hardening at scale | all | 100k-row seed, load tests, metrics for the three risks, security review | `docs/06-risks-and-monitoring.md` |

Dependencies if built: activation needs installation (done) and billing; billing needs subscription; subscription needs catalog and customer. Keep the "one phase at a time, ends green" rule from `README.md`.
