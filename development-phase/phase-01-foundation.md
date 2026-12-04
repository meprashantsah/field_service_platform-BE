# Phase 01 — Foundation

**Modules:** `shared` (+ empty module skeletons) · **Depends on:** nothing

## Goal
A runnable Spring Boot 4.2 / Java 25 modular-monolith skeleton with the quality gates in place, and the existing schema applied, before any business code.

## In scope
- Gradle (Groovy) project: `settings.gradle`, `build.gradle` (versions pinned there, no `libs.versions.toml`), wrapper, Java 25 toolchain. Versions pinned and verified against Maven Central (see the Assumption log).
- Base package `com.prashant.field_service_platform`, Lombok + `lombok.config`, Spotless + Checkstyle, compiler warnings on.
- Module skeletons with `package-info.java` (`@ApplicationModule(allowedDependencies…)`, `@NullMarked`) only for modules we build: `shared`, `branch`, `identity`, `audit`, `installation`, and read-only `customer` and `subscription`.
- `shared` kernel (keep it tiny): `Clock` bean, typed exceptions, RFC 7807 `@RestControllerAdvice` with stable `code`, `traceId`, field errors; pagination request/response.
- Flyway pointing at `src/main/resources/db/migration/` (existing `V1`–`V9`); `ddl-auto=validate`.
- **No Spring profiles:** one `application.yaml`, env-var placeholders, optional local `.env` (git-ignored) plus committed `.env.example`; Actuator health.
- `Dockerfile` (multi-stage, non-root), `docker-compose.yml` (PostgreSQL + app; MinIO deferred to Phase 04), `.gitignore`, `.editorconfig`.
- CI skeleton: JDK 25 → Gradle cache → lint → build/test.
- Tests: Testcontainers PostgreSQL base class, Modulith `verify()`, ArchUnit rules (controllers don't touch repositories, no field injection, no entities in APIs/events), "Flyway migrates an empty DB", error-advice shape test.

## Out of scope
Any business entity, authentication, idempotency, audit, RabbitMQ.

## Definition of done
- [ ] `./gradlew clean build` green from a fresh clone
- [ ] `docker compose up -d` starts PostgreSQL + the app; the app boots and `/actuator/health` is UP
- [ ] A deliberate boundary violation fails the Modulith/ArchUnit test (checked once, then reverted)
- [ ] Dependency versions pinned and recorded in the Assumption log
