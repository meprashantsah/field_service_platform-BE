# Demo guide

Everything runs on one laptop and works with Wi-Fi off. Two ways to show the same four scenarios: click through the **field app** (the frontend repo, the main demo), or run the **scripted** version (`scripts/demo.ps1`, the backup).

## Start it

```powershell
# backend: PostgreSQL + RustFS (photo storage) + app, demo data loaded (DEV_SEED_ENABLED=true in .env)
docker compose up -d --build

# frontend (../frontend): copy .env.example to .env, set BASE_URL to the backend address, then
docker compose up -d --build        # or: npm run dev
```

Or everything in one command from `../frontend` (database, storage, backend and the field app):

```powershell
docker compose -f docker-compose.full.yml up -d --build
```

The app answers on `SERVER_PORT` from `.env` (8080 by default), the field app on `FRONTEND_PORT`. Swagger UI is at `<backend>/swagger-ui.html` (log in with `POST /api/v1/auth/login`, then *Authorize* with the token) if you want to create or cancel jobs by hand.

The demo uses two pending **North** services that have no job yet, so reset the data between full runs:

```powershell
docker compose down -v              # deletes the demo database and stored photos
docker compose up -d
```

Accounts (password `Demo@1234` for all): `manager.north@example.test` (office, North), `engineer1@example.test` (field engineer, North and South), `manager.south@example.test` and `engineer2@example.test` (South only).

## The four scenarios

### 1. Complete a job offline, reconnect, watch it sync

1. In the field app's office side, sign in as `manager.north`, create a job for a pending service and assign it to **Esha Engineer**.
2. In another browser profile (or a private window), sign in as `engineer1`. The job appears under *My jobs*.
3. DevTools → Network → **Offline**. The status bar turns to *Offline*. Open the job, add a device (type, serial number), a material and a photo, and press *Save completion*. The item shows **Saved on device**.
4. Reload the page: it still opens, still signed in, and the item is still queued.
5. Switch the network back to **No throttling**. The item goes **Syncing → Synced** and the job shows COMPLETED.

What happened: the form was saved with a `syncId` and the job `version` it was based on. On reconnect the app registered each photo, uploaded it with the signed link, confirmed its SHA-256, and only then sent the completion.

### 2. Send the same submission again

The field app never sends one twice, so show it with the script (step 2 below) or Swagger UI: `POST /installation-jobs/{id}/completions` twice with an identical body. The second answer is `200` with `Idempotency-Replayed: true` and the same `submissionId`. The same `syncId` with a changed body is `409 SYNC_ID_REUSED`.

### 3. The office cancels while the engineer is offline

1. As in scenario 1, assign a second job to `engineer1`, and let the engineer's app pull it.
2. Engineer goes **Offline** and completes it (saved on device).
3. Manager cancels that job in the office panel.
4. Engineer goes back online: the item becomes **Needs review** (the server kept the work but did not apply it; reason `JOB_CANCELLED`).
5. Manager opens **Reviews**, sees the submission with its devices, materials and photos. *Approve* is refused (the job is cancelled, `409 SUBMISSION_NOT_REVIEWABLE`); *Reject* with a note closes it. Both are audited.

### 4. Another branch's ID gives 404

Signed in as `manager.south`, open a North job's URL (or `GET /installation-jobs/{northJobId}`): **404**, not 403, and it never appears in South's lists. `engineer2` submitting a completion for it also gets 404. This is checked at the database query, not only in the controller.

## Scripted run (backup)

```powershell
./scripts/demo.ps1                              # http://localhost:8080
./scripts/demo.ps1 -BaseUrl http://localhost:8081
```

It signs in as the four accounts, makes two jobs, uploads a real photo straight to storage, and checks every status code and result above (17 checks, exits 1 if any fails). The "offline" part is simulated by sending the queued submission late, which is exactly what the app does after reconnecting.

## If something goes wrong

- **Photo upload fails:** `STORAGE_PUBLIC_ENDPOINT` in the backend `.env` must be an address the browser (or script) can reach, default `http://localhost:9000`, and the frontend's `STORAGE_PUBLIC_HOST` must match its host. The signed link covers the host name.
- **"Need two North services without a job":** the demo data was already used; `docker compose down -v` and start again.
- **App will not start:** `JWT_SECRET`, `STORAGE_ACCESS_KEY` and `STORAGE_SECRET_KEY` are required in `.env`.
