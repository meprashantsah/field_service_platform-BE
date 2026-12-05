# Planned APIs (designed, not built)

These operations belong to the design but are not part of the built submission, so no controller serves
them and they are not in the generated [`openapi.yaml`](openapi.yaml). Everything that is built is
documented in the `*Api` interfaces next to the controllers and exported to `openapi.yaml`.

Conventions, as for the built API: paths are relative to `/api/v1`; JSON; `Instant` in UTC; money is a
string amount plus an ISO-4217 currency (`{ "amount": "799.0000", "currency": "INR" }`); errors are
`application/problem+json` with a stable `code` and a `traceId`; lists are paged (`page`, `size`, default 20,
max 100) unless noted; every operation is authorized by permission and scoped to the caller's branches,
and a record outside that scope answers `404`, not `403`. Operations that change state write an audit
record in the same transaction.

Common status codes: `400` malformed body · `401` not signed in · `403` signed in but not allowed to do this
action · `404` not found or not visible · `409` state conflict, duplicate, or stale version · `422` valid
shape but breaks a business rule.

## Customers

| Operation | Rules |
|---|---|
| `PATCH /customers/{customerId}` | Update contact details. Permission `customer:update`. Body: any of `fullName`, `email`, `phone` (same validation as registration). `409` on a duplicate email or phone. |
| `GET /customers/{customerId}/addresses` | List a customer's service addresses. Permission `customer:read`. |
| `PATCH /customers/{customerId}/addresses/{addressId}` | Edit one address. Services, jobs and invoices keep their own address snapshots, so history does not change. `If-Match` version header; `409` when stale. |

## Services

`ServiceStatus`: `PENDING` → `ACTIVE` ⇄ `SUSPENDED` → `CANCELLED`. A service carries the terms snapshot it
was sold with; its terms only move through an approved terms change (rule R6).

| Operation | Rules |
|---|---|
| `GET /services` | Services in the caller's branches. Query: `status`, `page`, `size`. |
| `GET /services/{serviceId}` | One service: number, customer, address, status, terms snapshot, `activatedAt`, `version`. |
| `POST /services/{serviceId}/suspend` | `ACTIVE` → `SUSPENDED`. `If-Match` required. `200` returns the service; `409` if not `ACTIVE` or stale. |
| `POST /services/{serviceId}/resume` | `SUSPENDED` → `ACTIVE`. Same codes. |
| `POST /services/{serviceId}/cancel` | Permission `service:cancel`. Body `{ "reason": "…" }`, 3–500 characters. `409` if already cancelled or stale. Cancelled services are kept, never deleted. |

### Terms changes

| Operation | Rules |
|---|---|
| `POST /services/{serviceId}/terms-changes` | Permission `service:terms-change:request`. `Idempotency-Key` header. `201` with the change in status `REQUESTED`; `409` if another change is already open. |
| `POST /terms-changes/{termsChangeId}/approve` | Permission `service:terms-change:approve`. The approver must differ from the requester (`403` `SELF_APPROVAL_NOT_ALLOWED`). Applies the new terms to the service; `409` if not `REQUESTED`. |

```json
// POST /services/{serviceId}/terms-changes
{ "toPlanVersionNumber": 2, "reason": "Customer asked for the faster plan", "effectiveDate": "2027-01-01" }
```

Validation: `toPlanVersionNumber` ≥ 1 and a published version; `reason` 3–500 characters;
`effectiveDate` not in the past. Statuses: `REQUESTED` → `APPROVED` → `APPLIED`, or `REJECTED`.

### Activation

A service can be activated only when both required checks pass: `INSTALLATION` (job completed) and `PAYMENT`
(first invoice paid), or when each failing check is covered by one approved, unexpired override.

| Operation | Rules |
|---|---|
| `GET /services/{serviceId}/activation-status` | Shows each check as passed, failed or overridden. |
| `POST /services/{serviceId}/activate` | Permission `activation:request`. `Idempotency-Key` header. Locks the service and **re-checks the policy inside the transaction**, so an earlier answer is never trusted. `200` returns the `ACTIVE` service (a repeat on an already active service replays `200`). `409` `ACTIVATION_CHECKS_FAILED` lists `failedChecks`. |
| `POST /services/{serviceId}/activation-overrides` | Permission `activation:override:request`. Covers **one** check. `Idempotency-Key` header. `409` `OVERRIDE_ALREADY_OPEN` when one is already open for that service and check. |
| `POST /activation-overrides/{overrideId}/approve` | Permission `activation:override:approve`. The approver can never be the requester (`403` `SELF_APPROVAL_NOT_ALLOWED`). `409` if not `REQUESTED` or already expired. |
| `POST /activation-overrides/{overrideId}/reject` | Rejects a `REQUESTED` override. `409` if it is no longer `REQUESTED`. |

```json
// GET /services/{serviceId}/activation-status  → 200
{
  "serviceId": "9c8b7a6d-5e4f-4a3b-9c2d-1e0f9a8b7c6d",
  "canActivate": false,
  "checks": [
    { "code": "INSTALLATION", "required": true, "satisfied": true,  "overriddenBy": null },
    { "code": "PAYMENT",      "required": true, "satisfied": false, "overriddenBy": null }
  ]
}
```

```json
// POST /services/{serviceId}/activate  → 409
{
  "title": "Activation checks not satisfied",
  "status": 409,
  "code": "ACTIVATION_CHECKS_FAILED",
  "detail": "Payment has not been received for this service.",
  "failedChecks": ["PAYMENT"],
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

```json
// POST /services/{serviceId}/activation-overrides
{ "checkCode": "PAYMENT", "reason": "Customer paid by cheque, clearing on Monday", "expiresAt": "2026-12-10T18:00:00Z" }
```

Validation: `checkCode` is `INSTALLATION` or `PAYMENT`; `reason` 10–500 characters; `expiresAt` in the
future. Override statuses: `REQUESTED` → `APPROVED` → `CONSUMED`, or `REJECTED` / `EXPIRED`.

## Billing

| Operation | Rules |
|---|---|
| `POST /services/{serviceId}/invoices` | Generate the initial invoice from the service's terms snapshot. Permission `invoice:create`. `Idempotency-Key` header. `201` returns the invoice; `409` `INITIAL_INVOICE_EXISTS` (a unique constraint backs this). |
| `GET /invoices` | Permission `invoice:read`. Query: `serviceId`, `status` (`ISSUED`, `PARTIALLY_PAID`, `PAID`, `CANCELLED`), `page`, `size`. |
| `GET /invoices/{invoiceId}` | One invoice with its lines: number, type (`INITIAL`, `RECURRING`), currency, `totalAmount`, `paidAmount`, `issuedAt`, `dueDate`. |
| `GET /payments` | Permission `payment:read`. **Keyset pagination**: query `customerId`, `cursor`, `size`; the answer carries `nextCursor`. |
| `GET /payments/{paymentId}` | One payment with its allocations. |

### Record a payment — `POST /payments`

Permission `payment:record`. The `Idempotency-Key` header (UUID) is **required**. Recording the payment,
its allocation rows, the invoice's paid amount and the audit record are one transaction.
Without `invoiceId`, the payment is allocated oldest invoice first (interim rule, open question Q6).

```json
// request
{
  "customerId": "7d5f1c2e-3a4b-4c5d-8e9f-0a1b2c3d4e5f",
  "invoiceId": "e1f2a3b4-c5d6-4e7f-8a9b-0c1d2e3f4a5b",
  "amount": { "amount": "799.0000", "currency": "INR" },
  "method": "BANK_TRANSFER",
  "reference": "UTR-4821907733",
  "receivedAt": "2026-12-02T08:10:00Z"
}
```

```json
// 201 Created (Location: /api/v1/payments/{id})
{
  "id": "f3a4b5c6-d7e8-4f9a-8b0c-1d2e3f4a5b6c",
  "paymentNumber": "PAY-00000018",
  "status": "ALLOCATED",
  "amount": { "amount": "799.0000", "currency": "INR" },
  "method": "BANK_TRANSFER",
  "allocations": [ { "invoiceId": "e1f2a3b4-c5d6-4e7f-8a9b-0c1d2e3f4a5b", "amount": "799.0000" } ],
  "receivedAt": "2026-12-02T08:10:00Z"
}
```

Validation: `customerId`, `amount`, `method` (`CASH`, `BANK_TRANSFER`, `CARD`, `ONLINE`) and `receivedAt` are
required; `amount` is greater than zero with at most 4 decimals and a 3-letter currency; `reference` up to 100
characters; `receivedAt` not in the future.

| Status | When |
|---|---|
| `201` | Recorded and allocated. |
| `200` | Same key and same body sent again: the original result is replayed (header `Idempotency-Replayed: true`) and no second payment is created. |
| `400` | Malformed body, or the `Idempotency-Key` header is missing or not a UUID. |
| `404` | Customer or invoice not found or not visible. |
| `409` | The invoice is already fully paid or cancelled. |
| `422` | Same key with a **different** body (`IDEMPOTENCY_KEY_REUSED`), currency differs from the invoice, or the amount is more than the invoice balance (`AMOUNT_EXCEEDS_BALANCE`). |

Payment statuses: `RECORDED` → `PARTIALLY_ALLOCATED` → `ALLOCATED`, or `REJECTED`.

### Provider callback — `POST /provider-callbacks/{provider}`

Design only (the brief names no provider, assumption A5). Called by the provider, so it is authenticated
by signature, not by a user token.

1. Verify the HMAC in the `X-Signature` header. Invalid: `401`, nothing stored.
2. Store the event first (inbox). A partial `UNIQUE (provider, provider_event_id)` index makes a duplicate
   delivery fail; that is acknowledged with `200` and **not processed again**.
3. Process in one transaction with a monotonic state machine. Late or out-of-order events are logged and
   never move a terminal state backwards.
4. Answer `200` only after the event is stored. The raw payload is kept.

```json
// request body (extra provider fields are kept)
{ "eventId": "evt_8f31c2", "type": "payment.succeeded" }
```

| Status | When |
|---|---|
| `200` | First delivery, or a duplicate. |
| `400` | No `eventId` or `type`, or the body is too large. |
| `401` | Signature missing or wrong. |

The flow is drawn in `docs/diagrams/03-seq-payment-callback.mmd`.
