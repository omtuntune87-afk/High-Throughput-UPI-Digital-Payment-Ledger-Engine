# Phase 2 - Foundation

Status: IN PROGRESS (started 2026-12-16)

## Objective
Create a runnable, tested Spring Boot foundation with PostgreSQL, Flyway, error handling, JSON logging/correlation IDs, health checks, Testcontainers integration proof, CI, and docs. No payment/ledger/auth features.

## Scope decisions (recorded in ADR 005)
- Single Maven module with package-level boundaries enforced by ArchUnit (no multi-module / no Spring Modulith yet).
- Spring Boot 4.1.3, Java 25, Maven wrapper (Maven 3.10.3 distribution, wrapper plugin 3.3.4).
- Web stack: `spring-boot-starter-webmvc` (Servlet/Tomcat) for simple REST foundation.
- PostgreSQL 16-alpine in Docker Compose with health check.
- Separate DB users: `ledger_migrator` (DDL owner for Flyway) and `ledger_app` (runtime DML only; no DDL). Docker init creates roles/db; Flyway runs as migrator.
- Flyway V1 creates `ledger` schema and grants only (no business tables).
- Structured console logging: ECS JSON (`logging.structured.format.console=ecs`) with MDC `correlation_id` + request fields.
- Actuator exposes only `health` and `info`; health details never shown; probes enabled for liveness/readiness.
- Central error contract (`ApiError`) for all handled errors; no stack traces / SQL / internal details leaked.
- CI: GitHub Actions `actions/checkout@v7`, `actions/setup-java@v6` (Temurin 25), `./mvnw verify`.

## Files
- Build/root: `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/wrapper/*`, `.gitignore`, `.env.example`, `docker-compose.yml`, `docker/postgres/init/01-create-roles.sh`, `README.md`
- App: `src/main/java/com/upiengine/ledger/LedgerApplication.java`
- Common: `common/error/ApiError.java`, `common/error/ErrorCode.java`, `common/error/ApiException.java`, `common/error/GlobalExceptionHandler.java`, `common/web/CorrelationIdFilter.java`
- Config: `config/ClockConfig.java`
- Resources: `src/main/resources/application.yml`, `src/main/resources/db/migration/V1__foundation_schema.sql`
- Tests: `architecture/PackageBoundaryTest.java`, `common/error/GlobalExceptionHandlerTest.java`, `common/web/CorrelationIdFilterTest.java`, `PostgresFlywayStartupIT.java`, `src/test/resources/application-test.yml`
- CI/docs: `.github/workflows/verify.yml`, `docs/adr/005-phase-2-foundation.md`, `docs/status.md`

## Tests / verification
- Unit/slice: correlation ID filter adds/propagates header+MDC; global exception handler returns safe `ApiError` (no stack trace) for validation/not-found/generic errors.
- ArchUnit: package boundaries (`common`/`config` independent; no cycles; only allowed dependencies).
- Testcontainers IT: PostgreSQL container starts, Spring context loads, Flyway applies V1, health/readiness endpoints UP, DB schema exists, migrator/app role separation is effective.
- Command: `./mvnw verify` (real output).
- Local smoke: `docker compose up -d`, app starts, curl health/readiness/missing-path, confirm ECS JSON log contains `correlation_id`.
- CI: push and confirm GitHub Actions green.

## Done when
- `./mvnw verify` passes.
- App starts locally against Docker Compose Postgres.
- CI workflow is green on GitHub.
- `docs/status.md` updated with real evidence.
