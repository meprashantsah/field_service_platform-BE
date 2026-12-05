# 02 — Edge cases: rules, prevention, and decisions we cannot assume

For each key requirement in the assignment: the **rule** the system follows, **how the API and the database prevent incorrect or duplicate actions**, the **tests** that prove it, and **business decisions that cannot safely be assumed** (with the interim approach; full list: Q1–Q9 in `development-phase/00-requirements-and-decisions.md`).

Everything marked *(verified)* was exercised against a real PostgreSQL 17 with the draft migrations (33 negative/behavioural checks, all passing).

---

## R1 — A customer can have several services/addresses; changing one must not affect the others

**Rule.** Services and addresses are independent rows. A service belongs to one customer and one address; editing, suspending or cancelling one service/address never writes to another. History is protected by **snapshots**: the installation job copies the address, the service copies the plan terms, invoice lines copy prices.

**API.** Services are created under `POST /customers/{id}/services`; address edits go to `PATCH /customers/{id}/addresses/{addressId}` and touch only that row; each service has its own `version`/`If-Match`. Nested IDs are verified to belong together (an address of another customer → 404).

**Database.** Composite FK `(address_id, customer_id)` → `customer_service_address(id, customer_id)` makes it impossible to attach another customer's address *(verified)*. `installation_job.address_snapshot` is a `jsonb` copy. No cascading updates between services. One open job per service and one completed job per service (partial unique indexes) *(verified)*.

**Tests.** Edit address A → service B/address B unchanged; cancel service A → service B `ACTIVE`; snapshot on a job survives a later address edit; wrong-customer address rejected.

**Cannot assume:** may two services share one address? (interim: yes); may a customer buy the same plan twice at one address? (decided: no while the first is pending or active; allowed again once it is suspended or cancelled); what happens to live services when an address is deactivated? (interim: deactivation is refused while non-cancelled services use it).

---

## R2 — Duplicate or delayed payment callbacks; client retries after a timeout

**Rule.** Any operation that may be repeated has exactly one effect. A duplicate returns the same outcome as the first attempt. Late or out-of-order notifications cannot move state backwards.

**API.**
- Client retries: `Idempotency-Key` header (required on `POST /payments`, recommended on all creating POSTs). Same key + same body → stored response replayed (`Idempotency-Replayed: true`); same key + different body → `422 IDEMPOTENCY_KEY_REUSED`; concurrent duplicate → `409 REQUEST_IN_PROGRESS`.
- Provider callbacks (design): verify signature → **insert the payment keyed by `(provider, provider_event_id)` first** (duplicate → acknowledge and stop) → process → acknowledge after commit. A duplicate delivery is acknowledged `200` without reprocessing. [Sequence](diagrams/exports/03-seq-payment-callback.png).
- Delayed/out-of-order events: status is a monotonic state machine; an older event (e.g. `SUCCESS` after `EXPIRED`) is stored as `IGNORED` with a reason and audited, never applied silently.

**Database.** `shared_idempotency_key UNIQUE (scope, idempotency_key)` *(verified)*; `billing_payment` partial unique `(provider, provider_event_id)` so one provider event can never create two payments *(verified)*; `CHECK (channel='PROVIDER') = (provider IS NOT NULL AND provider_event_id IS NOT NULL)` *(verified)*; `CHECK paid_amount <= total_amount` prevents over-allocation *(verified)*; one `INITIAL` invoice per service (partial unique) *(verified)*; `UNIQUE (payment_id, invoice_id)` on allocations.

**Why constraints:** two simultaneous duplicates both pass an application-level "does it exist?" check; only a unique constraint makes exactly one of them win.

**Tests.** Same key twice → one payment; concurrent duplicates (multi-threaded) → one payment; same key + different body → 422; duplicate provider event → one row, second delivery acknowledged; late event ignored; allocation rolls back atomically on failure.

**Cannot assume:** which provider and its callback format; idempotency-key retention (interim 24 h); refunds/chargebacks after activation; whether partial payments count as "paid" (Q1, Q6); manual payment verification for cash/bank transfer.

---

## R3 — Engineer completes offline and syncs later; the office changed or cancelled the job meanwhile

**Rule.** A completion is applied only if the job is still completable **by that engineer** and unchanged since the version they saw (`baseVersion`). Otherwise it is **neither silently applied nor silently dropped**: stored as `NEEDS_REVIEW` with all evidence, the engineer gets a clear `409`, and the office decides. A repeated sync returns the original result. Full protocol: [07-offline-sync-protocol.md](07-offline-sync-protocol.md); [sequence](diagrams/exports/02-seq-offline-completion-sync.png).

**API.** `POST /installation-jobs/{id}/completions` with `syncId` + `baseVersion`; `GET /installation-jobs/mine?updatedSince=` returns assigned jobs **and tombstones** for jobs removed/changed, so the app learns about cancellations; `POST /installation-completions/{id}/resolve` for the office; evidence uploaded separately and idempotently per `clientFileId`.

**Database.** `installation_completion_submission UNIQUE (job_id, sync_id)` *(verified)*; partial unique "one effective submission per job" (`APPLIED`/`APPROVED`) *(verified)*; `CHECK NEEDS_REVIEW ⇒ conflict_reason` *(verified)*; `installation_evidence UNIQUE (job_id, client_file_id)` *(verified)*; `job.version` optimistic lock; `ASSIGNED/IN_PROGRESS/COMPLETED ⇒ assigned_engineer_id NOT NULL` *(verified)*; one completed job per service.

**Tests.** Normal completion; duplicate `syncId` → same response, one effect; concurrent duplicates; completing a cancelled/reassigned/changed job → `NEEDS_REVIEW` + 409 with evidence preserved; engineer cannot complete another engineer's/branch's job (404); evidence retry idempotent; office approve/reject flows.

**Cannot assume:** who wins when both changed the job (**Q4**; interim: manual review, nothing auto-applied; strict rule — *any* change since `baseVersion` triggers review, even a harmless one); physical reality — if the engineer already installed equipment at a cancelled job, the office must reconcile the devices (inventory/returns are out of scope); maximum offline duration; required evidence (photo count, signature).

---

## R4 — A service must not become active until installation and payment checks pass, except via an explicit approved override

**Rule.** `ACTIVE` is reachable only through the activation use case. It evaluates the `ActivationPolicy` (a chain of checks) **inside a transaction holding a lock on the service**, never trusting an earlier request. Which checks apply comes from the plan version's `installationRequired` / `paymentRequired`, copied into the service's terms. An **override** is a separate record: scoped to one check, requested by one user, approved by a **different** user with `activation:override:approve`, with a reason, expiry and audit trail. [Sequence](diagrams/exports/04-seq-activation-gate.png).

**API.** `GET /services/{id}/activation-status` shows each check; `POST /services/{id}/activate` → `200` or `409 ACTIVATION_CHECKS_FAILED {failedChecks}`; override request/approve/reject endpoints; self-approval → `403 SELF_APPROVAL_NOT_ALLOWED`.

**Database.** `CHECK status IN ('ACTIVE','SUSPENDED') ⇒ activated_at NOT NULL` *(verified)*; `CHECK approved_by <> requested_by` on overrides *(verified)*; one open override per service+check (partial unique) *(verified)*; `CHECK` that a decided override has approver and timestamp; `CONSUMED ⇒ consumed_at`.

**Tests.** Without installation / without payment / with only a `NEEDS_REVIEW` submission → rejected; both satisfied → active; payment and installation completing concurrently activate exactly once; override: self-approval rejected, missing permission rejected, expired override ignored, approved override activates and is audited.

**Cannot assume:** what "payment satisfied" means (full first invoice? deposit?) (**Q1**); who may request/approve overrides, expiry and scope (**Q2**); whether an override may bypass both checks; automatic activation vs staff-triggered (interim: automatic attempt on events, staff can trigger manually).

---

## R5 — Roles and branch-level access; no cross-branch access by changing an ID

**Rule.** Authorization = *permission* (what you may do) **and** *branch scope* (where). Scope comes only from the user's grants in the token/database, never from the request. Records outside the scope are **indistinguishable from non-existent (404)**. Engineers additionally see only jobs assigned to them.

**API.** Every lookup by ID is `WHERE id = :id AND branch_id IN (:allowedBranches)` (mandatory scoped repository methods/specifications — a plain `findById` is forbidden by an ArchUnit rule). Lists are always filtered to the caller's branches; a `branchId` query parameter can only *narrow*. Nested resources are checked as a pair.

**Database.** Every branch-owned row carries `branch_id`, propagated with **composite FKs** `(parent_id, branch_id)`, so a child can never reference a parent in a different branch *(verified: address, service cases)*. Branch is immutable after creation. Indexes lead with `branch_id`.

**Tests.** User in branch A requests branch B's customer/service/job/invoice/payment by ID → 404 for every resource type; list endpoints return only own branches; `branchId` filter outside scope returns empty/404; engineer cannot read an unassigned job; token tampering rejected.

**Cannot assume:** can staff work in several branches (decided: no — manager, office staff and field engineer have exactly one branch; only an administrator may hold several); can an engineer be loaned to another branch (interim: needs a grant); does `ADMIN` see customer data (interim: **no** — admin manages branches/users/plans and needs a branch grant for operations); the exact permission matrix (**Q9**; initial matrix seeded in the identity migration).

---

## R6 — Prices/benefits change; existing subscriptions keep their purchased terms unless an explicit change is recorded

**Rule.** Plan versions are immutable once published; a change = a new version. A service stores a **snapshot** of its terms at purchase. Moving to new terms requires an explicit, approved `subscription_terms_change` row (who, when, why, old → new, effective date). Invoices copy prices at generation and are never recomputed.

**API.** `POST /plans/{id}/versions` (new draft) → `…/publish`; `POST /services` copies the terms; `POST /services/{id}/terms-changes` + `…/approve` is the only way terms move.

**Database.** Trigger `catalog_plan_version_guard` rejects any update of commercial columns once `PUBLISHED`, rejects deleting published versions, and only allows `PUBLISHED → RETIRED` *(verified)*; at most one draft per plan (partial unique); `terms_*` columns live on `subscription_service`; `CHECK approved_by <> requested_by` on terms changes; `from_plan_version_id <> to_plan_version_id`.

**Tests.** Publish v2 → services bought on v1 unchanged; editing a published version fails; terms change without approval does nothing; invoice amount equals the snapshot after a plan change.

**Cannot assume:** when an approved change takes effect (immediately / next cycle) and pro-rating (**Q3**, interim: next billing cycle, no pro-rating); whether a version may be back-dated; whether retiring a plan affects existing subscribers (interim: no).
