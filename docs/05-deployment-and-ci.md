# 05 — Deployment and CI

Covers assignment section 4 (Dockerfile/Compose + simple CI). These are the real files in the repository, not outlines.

## Local / demo deployment (`docker-compose.yml`)
`docker compose up -d` starts three services; every value comes from `.env` (copy `.env.example`, set `JWT_SECRET` and the two `STORAGE_*` keys).

| Service | Image | Notes |
|---|---|---|
| `postgres` | `postgres:17-alpine` | named volume, `pg_isready` health check, port `DB_PORT` |
| `storage` | `rustfs/rustfs:1.0.7` | S3-compatible store for evidence photos (MinIO's image is no longer pullable); port 9000; same key pair as the app |
| `app` | built from `Dockerfile` | waits for a healthy database; port `SERVER_PORT` → 8080 |

`docker compose up -d postgres storage` plus `./gradlew bootRun` is the developer loop. `docker compose down -v` resets all data (demo data is reloaded when `DEV_SEED_ENABLED=true`). Flyway applies every migration at start. The frontend has its own compose file and is served by nginx (see its README); it forwards `/api` and photo uploads to this stack.

## Dockerfile (multi-stage, non-root)
Build stage `eclipse-temurin:25-jdk-alpine` runs `bootJar` (tests and lint run in CI, because tests need Docker) and extracts the layered jar. Runtime stage `eclipse-temurin:25-jre-alpine` runs `apk upgrade` (so OS fixes newer than the base image are in), then runs as an unprivileged `app` user, with a health check on `/actuator/health`. The image carries no secrets: everything is read from the environment at start.

## Configuration (12-factor, environment only, no Spring profiles)
| Variable | Purpose |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` (`DB_NAME`, `DB_PORT` for Compose) | PostgreSQL |
| `JWT_SECRET` | signs login tokens (at least 32 characters, required) |
| `SERVER_PORT` | host port of the app |
| `DEV_SEED_ENABLED` | `true` loads demo branches, users and customers (local only) |
| `DEV_SEED_EXTRA` | `true` also loads more plans, customers and jobs in every state (needs `DEV_SEED_ENABLED`) |
| `STORAGE_ENDPOINT`, `STORAGE_PUBLIC_ENDPOINT`, `STORAGE_BUCKET`, `STORAGE_ACCESS_KEY`, `STORAGE_SECRET_KEY` | evidence storage; the public endpoint is what browsers use in signed links |

Secrets are never committed; `.env` is git-ignored. In production they come from a secret manager and S3 works by changing the `STORAGE_*` values.

## API documentation
springdoc serves the live OpenAPI at `/v3/api-docs` and Swagger UI at `/swagger-ui.html`; both are public because they describe the API and contain no data (restrict them at the proxy in production). `docs/api/openapi.yaml` is that output exported and committed; `OpenApiSpecTest` fails the build when it is out of date (refresh with `OPENAPI_UPDATE=true ./gradlew test --tests '*OpenApiSpecTest'`). The documentation itself is written in the `*Api` interfaces next to the controllers.

## CI (`.github/workflows/ci.yml`, GitHub Actions)
Order: **lint → build and test → report upload → image → vulnerability scan**.

1. `./gradlew spotlessCheck checkstyleMain checkstyleTest`
2. `./gradlew build`: compile with warnings, all tests on real PostgreSQL and RustFS through Testcontainers (GitHub runners have Docker), Spring Modulith `verify()`, ArchUnit, Flyway on an empty database, the OpenAPI consistency test and the query-plan test
3. upload `build/reports`
4. `docker build`
5. Trivy scans the built image (the jars and the OS packages) and fails the job on any **fixable HIGH or CRITICAL** finding

Dependabot (`.github/dependabot.yml`) opens weekly pull requests for Gradle dependencies, Actions and base images. Pull requests must pass every step. Publishing the image is not set up (no registry in scope).

A Trivy run on the first build flagged nine HIGH findings in the Alpine base packages (BusyBox, OpenSSL); the `apk upgrade` line in the Dockerfile cleared them, and the Java dependencies were clean.
