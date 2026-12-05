# Planned APIs (designed, not built)

These operations belong to the design but are not part of the built submission, so no controller
serves them and they are not in the generated `openapi.yaml`. Everything that is built is documented
in the `*Api` interfaces next to the controllers and exported to [`openapi.yaml`](openapi.yaml). Paths are relative to `/api/v1`.

## Customers

| Operation | What it does |
|---|---|
| `PATCH /customers/{customerId}` | Update contact details (permission `customer:update`) |
| `GET /customers/{customerId}/addresses` | List a customer's service addresses |
| `PATCH /customers/{customerId}/addresses/{addressId}` | Edit one address. Existing services, jobs and invoices keep their own snapshots. |

## Services

| Operation | What it does |
|---|---|
| `GET /services` | List services in the caller's branches |
| `GET /services/{serviceId}` | Get a service |
| `POST /services/{serviceId}/suspend` | Suspend an ACTIVE service |
| `POST /services/{serviceId}/resume` | Resume a SUSPENDED service |
| `POST /services/{serviceId}/cancel` | Cancel a service (permission `service:cancel`) |
| `POST /services/{serviceId}/terms-changes` | Request an explicit change of this service's terms (permission `service:terms-change:request`) |
| `POST /terms-changes/{termsChangeId}/approve` | Approve and apply (permission `service:terms-change:approve`; approver must differ from requester) |
| `GET /services/{serviceId}/activation-status` | Which activation checks pass, fail or are covered by an override |
| `POST /services/{serviceId}/activate` | Activate a service (permission `activation:request`) |
| `POST /services/{serviceId}/activation-overrides` | Request an override for ONE check (permission `activation:override:request`) |
| `POST /activation-overrides/{overrideId}/approve` | Approve (permission `activation:override:approve`; the approver can never be the requester) |
| `POST /activation-overrides/{overrideId}/reject` | Reject an override request |

## Billing

| Operation | What it does |
|---|---|
| `POST /services/{serviceId}/invoices` | Generate the initial invoice from the service's terms snapshot (permission `invoice:create`) |
| `GET /invoices` | List invoices in the caller's branches (permission `invoice:read`) |
| `GET /invoices/{invoiceId}` | Get an invoice with its lines |
| `POST /payments` | Record a payment received by staff and allocate it (permission `payment:record`) |
| `GET /payments` | List payments (keyset pagination; permission `payment:read`) |
| `GET /payments/{paymentId}` | Get a payment with its allocations |
| `POST /provider-callbacks/{provider}` | Payment-provider notification (DESIGN — built as a stretch; authenticated by signature, not JWT) |
