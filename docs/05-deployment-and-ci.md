# 05 — Deployment and CI outline

Covers assignment section 4 (Dockerfile/Compose + simple CI outline). These are **outlines**: the real files are created in Phase 01 (Compose/skeleton CI) and finalised in Phase 05.

## Local / demo deployment (Docker Compose)
```yaml
# docker-compose.yml (outline)
services:
  postgres:
    image: postgres:16
    environment: { POSTGRES_DB: fieldservice, POSTGRES_USER: app, POSTGRES_PASSWORD: ${DB_PASSWORD:-app} }
    ports: ["5432:5432"]
    volumes: [pgdata:/var/lib/postgresql/data]
    healthcheck: { test: ["CMD-SHELL", "pg_isready -U app -d fieldservice"], interval: 5s, retries: 10 }
  minio:                                  # S3-compatible evidence storage
    image: minio/minio
    command: server /data --console-address ":9001"
    environment: { MINIO_ROOT_USER: ${S3_ACCESS_KEY:-minio}, MINIO_ROOT_PASSWORD: ${S3_SECRET_KEY:-minio12345} }
    ports: ["9000:9000", "9001:9001"]
    volumes: [miniodata:/data]
  app:
    build: .
    depends_on: { postgres: { condition: service_healthy }, minio: { condition: service_started } }
    environment:
      SPRING_PROFILES_ACTIVE: local
      DB_URL: jdbc:postgresql://postgres:5432/fieldservice
      DB_USER: app
      DB_PASSWORD: ${DB_PASSWORD:-app}
      S3_ENDPOINT: http://minio:9000
      JWT_SIGNING_KEY: ${JWT_SIGNING_KEY}          # required, no default
    ports: ["8080:8080"]
    healthcheck: { test: ["CMD", "wget", "-qO-", "http://localhost:8080/actuator/health/readiness"], interval: 10s, retries: 10 }
  # rabbitmq: only if the RabbitMQ extension is built (development-phase/later-extensions.md)
volumes: { pgdata: {}, miniodata: {} }
```
Flyway runs on application start and applies every module's migrations in version order.

## Dockerfile outline (multi-stage, non-root)
```dockerfile
FROM gradle:jdk25 AS build              # JDK 25 toolchain image (verify tag when implementing)
WORKDIR /src
COPY . .
RUN ./gradlew --no-daemon bootJar -x test

FROM eclipse-temurin:25-jre             # JRE 25 (verify tag)
RUN useradd --system --uid 10001 app
USER app
WORKDIR /app
COPY --from=build /src/build/libs/*.jar app.jar
EXPOSE 8080
HEALTHCHECK --interval=30s CMD wget -qO- http://localhost:8080/actuator/health/liveness || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
```

## Configuration (12-factor, all via environment)
| Variable | Purpose |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL connection |
| `JWT_SIGNING_KEY`, `JWT_ACCESS_TTL`, `JWT_REFRESH_TTL` | token signing/lifetimes |
| `S3_ENDPOINT`, `S3_BUCKET`, `S3_ACCESS_KEY`, `S3_SECRET_KEY` | evidence storage |
| `PROVIDER_HMAC_SECRET` | callback signature verification (stretch) |
| `SPRING_PROFILES_ACTIVE` | `local` / `test` / `prod` |
Secrets are never committed; `.env` is git-ignored; production uses a secret manager.

## CI pipeline outline (GitHub Actions or equivalent)
```yaml
name: ci
on: [push, pull_request]
jobs:
  build-test:
    runs-on: ubuntu-latest                # Docker available for Testcontainers
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: '25' }
      - uses: gradle/actions/setup-gradle@v4        # caches Gradle
      - name: Lint
        run: ./gradlew spotlessCheck checkstyleMain checkstyleTest
      - name: Build + unit/integration tests (Testcontainers PostgreSQL)
        run: ./gradlew build              # includes Modulith verify() + ArchUnit + Flyway migration test
      - name: Upload reports
        if: always()
        uses: actions/upload-artifact@v4
        with: { name: reports, path: build/reports }
      - name: Dependency vulnerability scan
        run: ./gradlew dependencyCheckAnalyze      # or Dependabot / OSV scanner
  docker-image:
    needs: build-test
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - run: docker build -t fieldservice-backend:${{ github.sha }} .
```
Stages: **build → lint → test → security scan → image**. Pull requests must pass all stages; `main` additionally publishes the image. A SQL-level job can also run the migrations against an empty PostgreSQL and the constraint checks in `src/test/resources/db/`.
