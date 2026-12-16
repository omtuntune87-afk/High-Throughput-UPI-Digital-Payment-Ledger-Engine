# UPI Payment & Ledger Engine (SIMULATED)

Educational, **SIMULATED** UPI-style payment and double-entry ledger engine.

- No real NPCI / UPI / bank integration.
- No production-readiness or compliance claims.
- Money-movement features are not implemented yet; Phase 2 provides foundation only.

## Current status

Phase 2 (foundation) is in progress. See [`docs/status.md`](docs/status.md) for factual status and verification evidence.

## Stack

- Java 25
- Spring Boot 4.1.3
- Maven wrapper (`./mvnw`)
- PostgreSQL 16 (Docker Compose)
- Flyway
- JUnit 5 + Testcontainers
- GitHub Actions CI (`./mvnw verify`)

## Prerequisites

- JDK 25
- Docker (for PostgreSQL/Testcontainers/local run)

## Local setup

1. Copy env template (optional; defaults match compose/app config):

```bash
cp .env.example .env
```

2. Start PostgreSQL:

```bash
docker compose up -d db
docker compose ps
```

The DB init script creates separate users:
- `ledger_migrator` (Flyway DDL owner)
- `ledger_app` (runtime DML user)

3. Run the app:

```bash
./mvnw spring-boot:run
```

The app uses:
- app datasource: `ledger_app` (`LEDGER_APP_USER` / `LEDGER_APP_PASSWORD`)
- Flyway datasource: `ledger_migrator` (`LEDGER_MIGRATOR_USER` / `LEDGER_MIGRATOR_PASSWORD`)

## Verification

Run all tests (unit + ArchUnit + Testcontainers integration):

```bash
./mvnw verify
```

## Health endpoints

```bash
curl -i http://localhost:8080/actuator/health
curl -i http://localhost:8080/actuator/health/liveness
curl -i http://localhost:8080/actuator/health/readiness
```

## Error contract (foundation)

Errors return a safe JSON body (no stack traces/internal details):

```json
{
  "timestamp": "2026-12-16T00:00:00Z",
  "status": 404,
  "error": "Not Found",
  "code": "RESOURCE_NOT_FOUND",
  "message": "Resource not found",
  "path": "/missing",
  "correlationId": "...",
  "errors": []
}
```

Pass `X-Correlation-Id` to propagate a correlation ID; the service also returns it in the response header and includes it in ECS JSON logs.

## CI

GitHub Actions workflow: [`.github/workflows/verify.yml`](.github/workflows/verify.yml) runs `./mvnw verify` on pushes/PRs.

## Docs

- [`docs/implementation-plan.md`](docs/implementation-plan.md)
- [`docs/status.md`](docs/status.md)
- [`docs/adr/`](docs/adr/)
- [`AGENTS.md`](AGENTS.md)
