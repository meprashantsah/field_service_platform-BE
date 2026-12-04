# 06 — Performance and reliability risks, monitoring and investigation

Three likely risks, each with why it is likely here, what to measure, when to alert, how to investigate and what the design already does about it.

## Risk 1 — Duplicate/late callbacks and retries overwhelm or corrupt the payment/idempotency path
**Why likely.** Providers retry aggressively on any non-2xx; mobile/office clients retry on timeouts; both can arrive concurrently with the original. Failure modes: lock contention on a hot payment/invoice row, an idempotency table that grows without bound, provider events stuck unprocessed.

**Signals (Micrometer metrics + logs)**
| Metric | Meaning | Alert when |
|---|---|---|
| `idempotency_replays_total`, `idempotency_in_progress_conflicts_total` | duplicates absorbed / concurrent duplicates | replay ratio > 20 % for 10 min (client or provider misbehaving) |
| `provider_callback_total{outcome}` (processed / duplicate / ignored / failed) | callback pipeline health | failed ratio > 1 % or no callbacks for 30 min during business hours |
| `payment_allocation_duration_seconds` (p95), `db_lock_wait_seconds` | contention | p95 > 500 ms |
| row count / size of `shared_idempotency_key` | cleanup working | no cleanup in 2 h or table > 10 M rows |

**Investigate.** Search logs by `traceId` / `providerEventId`; `SELECT status, count(*), min(received_at) FROM billing_payment WHERE channel = 'PROVIDER' GROUP BY 1`; `pg_stat_activity` + `pg_locks` for blocked allocation transactions; `EXPLAIN (ANALYZE, BUFFERS)` on the allocation query.

**Already mitigated.** Unique constraints make duplicates cheap and correct; payment row keyed by the provider event id inside one short transaction; scheduled sweep for stuck events; keyset pagination for payments; TTL cleanup index.

## Risk 2 — Offline sync bursts and evidence uploads (reliability of the field flow)
**Why likely.** Engineers reconnect at the same time (start/end of shift or after an outage) and sync many completions with large photos; uploads fail on poor networks; conflicts pile up when the office edits jobs.

**Signals**
| Metric | Meaning | Alert when |
|---|---|---|
| `completion_submissions_total{status}` (APPLIED / NEEDS_REVIEW / replay) | sync outcomes | NEEDS_REVIEW ratio > 10 % or review queue age > 1 working day |
| `sync_request_duration_seconds` (p95/p99) | API latency during bursts | p95 > 1 s |
| `evidence_slots_pending_total`, `evidence_upload_confirm_failures_total` | uploads not finishing | pending > 15 min old, or failure rate > 5 % |
| object-storage 4xx/5xx, bucket size growth | storage health/cost | any sustained 5xx; growth beyond forecast (~9 GB/day) |
| HikariCP active/pending connections | pool saturation | pending > 0 for 1 min |

**Investigate.** Filter logs on `syncId`/`jobId`; look at the `NEEDS_REVIEW` list grouped by `conflict_reason` (many `JOB_CHANGED` = office editing jobs too eagerly → rethink Q4); check for stuck `PENDING_UPLOAD` evidence; load-test a burst of N concurrent completions and watch connection pool + row locks.

**Already mitigated.** Pre-signed uploads bypass the app; evidence and completion are separate, idempotent calls; batch endpoint (≤ 50) with per-item results; `FOR UPDATE` only on the single job row; slot cleanup job; stale submissions are parked, not retried forever.

## Risk 3 — Branch-scoped list/search queries degrade as data grows (≈100k customers, millions of rows over time)
**Why likely.** Every list is filtered by `branch_id IN (…)` plus status/search/sort; missing composite indexes, N+1 queries, `OFFSET` pagination on deep pages, and unbounded audit growth show up first in the operations panel.

**Signals**
| Metric | Meaning | Alert when |
|---|---|---|
| `http_server_requests_seconds{uri,quantile}` per list endpoint | user-visible latency | p95 > 800 ms |
| `pg_stat_statements` top queries by total time / mean time | slow SQL | any query mean > 200 ms or seq scan on a large table |
| Hikari pending threads; DB CPU; cache hit ratio | saturation | pending > 0, hit ratio < 95 % |
| `audit_record` / `installation_*` table sizes | growth | audit > 50 M rows (partition) |

**Investigate.** `EXPLAIN (ANALYZE, BUFFERS)` on the slow query with a realistic branch; check the index list in [03-database.md](03-database.md); enable Hibernate statistics in a test to catch N+1; compare `size` vs latency to find deep-offset pagination → switch to keyset.

**Already mitigated.** Indexes lead with `branch_id` and match the sorts; prefix-search indexes; DTO projections for list screens; page size capped at 100; keyset pagination for payments/audit.

**Checked on 30,000 jobs (Phase 05).** `QueryPlanTest` fills `installation_job` (30,000 rows over 17 branches and 401 engineers), the assignment table (30,000) and the submissions (10,000) inside a transaction with foreign keys off, runs `ANALYZE`, and asserts the plans of the hot installation queries. It runs in CI.

| Query | Plan | Time |
|---|---|---|
| Office job list (`branch_id IN`, status, sort by start) | bitmap scan on `ix_job_branch_status_start`, top-N sort | 0.6 ms |
| Engineer first pull (assignee, branches, active statuses) | `BitmapAnd` of `ix_job_assignee_updated` and `ix_job_branch_status_start` | 0.5 ms |
| Review queue (`NEEDS_REVIEW`) | partial index `ix_submission_review_queue` | 0.2 ms |
| Engineer incremental pull, taken-away jobs | `ix_assignment_engineer_unassigned` | 0.1 ms |
| Engineer incremental pull, changed jobs | `BitmapOr` of `ix_job_assignee_updated` and the primary key | 0.1 ms |

The check found a real problem: the first form of the incremental pull (one query with `OR ... id IN (subquery)`) read **all 30,000 jobs on every sync** (a sequential scan, 7 ms, growing with the table) because PostgreSQL cannot use an index for an `OR` that contains a subquery. It now looks up the engineer's recently unassigned job ids first (indexed) and passes them as a list, so both halves of the `OR` use an index. The 100k-row seed and audit-list plans were not run (the audit table cannot be cleaned up by design); the customer and service lists are design only.

## Cross-cutting observability
Actuator health/readiness (DB, storage), Micrometer → Prometheus/Grafana, JSON logs with `traceId` propagated into Problem Details, and an alert runbook per metric above. Business KPIs worth a dashboard: jobs completed/day, review-queue size and age, unallocated payments, services stuck in `PENDING` > N days.
