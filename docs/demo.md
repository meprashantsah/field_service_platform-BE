# Demo guide

Everything runs on one laptop and works with Wi-Fi off. Two ways to show it: click through the **web app** (the frontend repo, the main demo), or run the **scripted** version (`scripts/demo.ps1`, the backup).

## Start it

Everything in one command from `../frontend` (database, storage, backend and the web app, demo data loaded):

```powershell
docker compose -f docker-compose.full.yml up -d --build
```

The web app is on `FRONTEND_PORT` (3000 by default), the API on `SERVER_PORT` (8080). Swagger UI is at `<backend>/swagger-ui.html` (log in with `POST /api/v1/auth/login`, then *Authorize* with the token).

Reset the data before every full run, because the demo uses up its services and jobs:

```powershell
docker compose -f docker-compose.full.yml down -v   # deletes the demo database and stored photos
docker compose -f docker-compose.full.yml up -d
```

Accounts (password `Demo@1234` for all):

| Account | Role |
|---|---|
| `admin@example.test` | Administrator (North and South): users, plans and the audit log only, no customer data |
| `manager.north@example.test` | Branch manager, North (office) |
| `engineer1@example.test` | Field engineer **Esha**, North |
| `manager.south@example.test` | Branch manager, South |
| `engineer2@example.test`, `engineer3@example.test` | Field engineers, South |

Set up two browser windows: one for the office (laptop width) and one for the engineer (a phone-sized window or a private window, with DevTools → Network open so you can switch it to **Offline**).

## The demo, in order

### 1. The administrator sets up people (`admin@example.test`)

1. The admin lands on **Users**. Say: the admin manages people and branches only and sees no customer data.
2. Click **Add user**. Create a manager, choosing a branch and a role. Say: a manager, office staff or engineer belongs to exactly one branch; only an admin can span several.
3. On the new user's card, open the three-dot menu: **Update role**, **Update branch** and **Disable account**. Each one asks *Are you sure…?* before anything changes; *Yes, disable* signs that person out at once. Your own card has no menu.
4. Open **Audit log**. The create and the disable are there, and each tab has a one-line description.
5. Open **Plans**. Click **Add plan**: it starts as a draft, so it is not sold yet. Publish it (*Yes, publish*) and it appears in the plan list when the office registers a customer. Then **New version**, change the price and save: the old version is still the one sold until you publish the new one. Say: a published version never changes, so customers keep the terms they bought.

### 2. The office registers a customer (`manager.north@example.test`)

1. Open **Customers**. Show the search by name, phone or number.
2. Click **Register customer**. Enter a name, a phone number and an address, choose the plan, and save.
3. The customer page shows the address and the new service as **PENDING**.
4. Optional: register the same phone number again. The form shows the error beside the field (one phone per branch).

### 3. The office creates and assigns the job

1. On the customer page, the new service has a **Create job** button. Press it. (Or open **Installation jobs → New job** and search for the customer.)
2. The service card shows the customer, phone, plan and price, and the installation address with its access notes. It is already chosen.
3. Optionally set the visit start and end, and choose **Esha Engineer**. The summary says this job is the installation check and the service stays pending until it is completed.
4. Press **Create and assign job**. The job page opens: customer and service on the left (with *Before the service goes active*), the visit on the right, status ASSIGNED.
5. Open the three-dot menu: *Reassign engineer*, *Reschedule visit*, *Cancel job*. Cancel asks "Are you sure you want to cancel this job?" first. Show the **History** under the job (it comes from the audit log).
6. Back on **Installation jobs**, the counters at the top and the table show the same job with customer, plan, engineer and visit time.

### 4. Complete the job offline, reconnect, watch it sync (`engineer1@example.test`, phone window)

1. The job appears under *My jobs* (press *Sync now* if it has not yet).
2. DevTools → Network → **Offline**. The bar turns to *Offline*.
3. Open the job, add a device (type, serial number), a material and a photo, and press *Save completion*. The item shows **Saved on device**.
4. Reload the page. It still opens, you are still signed in, and the item is still queued.
5. Set the network back to online. The item goes **Syncing → Synced**.
6. In the office window, reload the job. It shows **COMPLETED**.
7. On the phone, the job has left *My jobs*. Open the **History** tab: it is listed there as completed (finished and cancelled jobs live there, read online).

What happened: the form was saved with a `syncId` and the job `version` it was based on. On reconnect the app registered each photo, uploaded it with a signed link, confirmed its SHA-256, and only then sent the completion.

### 5. Send the same submission again (Swagger UI or the script)

The app never sends one twice, so show it with the script (step 2 of its output) or Swagger UI: `POST /installation-jobs/{id}/completions` twice with an identical body. The second answer is `200` with `Idempotency-Replayed: true` and the same `submissionId`. The same `syncId` with a changed body is `409 SYNC_ID_REUSED`.

### 6. The office cancels while the engineer is offline

1. Register a second customer and sell a plan (step 2), then create a job for it and assign it to Esha. Let the engineer's app pull it.
2. The engineer goes **Offline** and completes it (saved on device).
3. In the office, open the job's three-dot menu and **cancel** it (answer *Yes, cancel job*).
4. The engineer goes back online. The item becomes **Needs review**: the server kept the work but did not apply it (reason `JOB_CANCELLED`).
5. In the office, open **Field reports → Needs review**. The card names the job, customer, address and engineer, says why it needs review (job cancelled, with the cancel reason and time), and shows what the engineer reported (devices, materials, notes, photos) beside the office record now.
6. *Approve* is disabled with the reason (the job is cancelled; the server also refuses it with `409 SUBMISSION_NOT_REVIEWABLE`). *Reject* asks "Are you sure…?", takes an optional note and closes it. Both are audited.

### 7. Another branch gets 404 (`manager.south@example.test`)

Open a North job's URL (or `GET /installation-jobs/{northJobId}`). The answer is **404**, not 403, and the job never appears in South's lists. `engineer2` submitting a completion for it also gets 404. Say: this is checked in the database query, not only in the controller.

### 8. Close on the audit log (admin)

Sign in as the admin and open **Audit log**. The customer, job, report, review and user changes from the demo are all recorded, with who did what and when.

## Scripted run (backup)

```powershell
./scripts/demo.ps1                              # http://localhost:8080
./scripts/demo.ps1 -BaseUrl http://localhost:8081
```

It signs in as the accounts above and runs, in order: register a customer and sell a plan (with the duplicate-phone, admin and other-branch checks), the admin creating and publishing a plan, complete a job with a real photo uploaded straight to storage, send it again, cancel and review, and the other-branch 404s. 29 checks; it exits 1 if any fails. The "offline" part is simulated by sending the queued submission late, which is exactly what the app does after reconnecting. Run it once per fresh database. It was last run against the stack above with all 29 passing.

## If something goes wrong

- **Photo upload fails:** `STORAGE_PUBLIC_ENDPOINT` in the backend `.env` must be an address the browser (or script) can reach, default `http://localhost:9000`, and the frontend's `STORAGE_PUBLIC_HOST` must match its host. The signed link covers the host name.
- **"Need a North service without a job":** the demo data was already used; reset it with `down -v` and start again.
- **"Phone already registered":** use a different phone number, or reset the data.
- **App will not start:** `JWT_SECRET`, `STORAGE_ACCESS_KEY` and `STORAGE_SECRET_KEY` are required in `.env`.
