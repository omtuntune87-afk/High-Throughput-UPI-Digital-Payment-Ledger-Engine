# ADR 005 - Phase 2 Foundation Boundaries and Database Roles

- Status: Accepted
- Date: 2026-12-16
- Phase: 2

## Context

The repository started empty. Phase 2 needs a runnable, testable foundation without adding payment/ledger/auth behavior. The project rules require asking before architecture choices that affect correctness or structure, but this session explicitly instructed continuing through all phases; this ADR records the decisions made.

## Decisions

### 1. Single Maven module, package boundaries enforced by ArchUnit
- One Maven module (`com.upiengine.ledger`) with top-level packages for future modules (`auth`, `user`, `account`, `payment`, `ledger`, etc.).
- ArchUnit enforces that `common` and `config` do not depend on business modules and that top-level module packages remain free of cycles.
- Rationale: smallest correct foundation for a modular monolith; avoids premature multi-module/build complexity while still making boundaries explicit and testable.

### 2. Web/runtime baseline
- Spring Boot 4.1.3 (latest 4.1.x OSS patch at time of implementation), Java 25, Maven wrapper.
- `spring-boot-starter-webmvc` (Servlet/Tomcat) for the REST foundation.
- Actuator exposes only `health` and `info`; health details/components never exposed; liveness/readiness probes enabled.

### 3. Separate database users
- Docker initializes two non-admin roles:
  - `ledger_migrator`: owns `ledger` schema, runs Flyway DDL.
  - `ledger_app`: runtime user with `CONNECT` + schema `USAGE` and table/sequence DML privileges granted by default privileges; no schema CREATE.
- Flyway uses migrator credentials; application datasource uses app credentials.
- Rationale: least privilege and prevents accidental runtime DDL.

### 4. Error/logging contract
- All handled errors return one JSON `ApiError` shape with `timestamp,status,error,code,message,path,correlationId,errors`.
- No stack traces, exception class names, SQL, or internal details are returned.
- `X-Correlation-Id` is accepted when safe, otherwise generated; value is stored in MDC (`correlation_id`), echoed in response header, and included in errors. Console logs use ECS structured JSON.

### 5. Migration baseline
- `V1__foundation_schema.sql` contains schema grants/default-privilege hardening only. No business tables.
- Rationale: proves Flyway + role separation before money-moving schema exists.

## Consequences

- Business modules can be added as packages with clear dependency rules.
- The app cannot apply DDL at runtime with the normal datasource.
- Future migrations must be written to run as `ledger_migrator` and must grant only required privileges to `ledger_app`.
- Integration tests must provision both roles (Testcontainers init script) to match production-like startup.
