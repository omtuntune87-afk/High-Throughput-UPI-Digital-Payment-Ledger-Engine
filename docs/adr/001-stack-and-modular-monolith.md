# ADR 001: Stack and Modular Monolith

- **Status:** Accepted (Phase 1)
- **Date:** 2026-12-14
- **Deciders:** Project owner (via instructions) + implementation agent
- **Related:** `AGENTS.md`, `docs/implementation-plan.md`, `docs/assessment.md`

## Context

The repository and the old project folder were both empty at assessment time. There was no existing code or build to preserve. The project requires a UPI-style **simulated** payment/ledger engine with strong correctness guarantees (atomic money movement, idempotency, concurrency safety, immutable ledger).

The implementation plan proposes a modular monolith with one PostgreSQL database and internal module boundaries. `AGENTS.md` provides a default stack to use when the repo does not already use another.

## Decision

1. **Adopt the default stack** (no existing stack to conflict with):
   - Java 25
   - Spring Boot 4.1.x
   - Maven wrapper
   - PostgreSQL
   - Flyway
   - JUnit 5
   - Testcontainers
   - Redis and Kafka only in phases that need them

2. **Use a modular monolith** as the architecture style.
   - One deployable application.
   - One PostgreSQL database for transactional consistency.
   - Modules separated by Java packages/interfaces and enforced later with ArchUnit or Spring Modulith.
   - Cross-module communication via Java interfaces and outbox/domain events (async where appropriate).

3. **Do not add Redis/Kafka in early phases** unless a phase explicitly requires them.

## Rationale

- **Correctness first:** a payment/ledger flow needs local ACID atomicity. A modular monolith with one DB avoids distributed transaction/saga complexity.
- **Simplicity for an empty repo:** default stack gives a clear, testable baseline with strong Java ecosystem support.
- **Evolvability:** module boundaries keep the option to extract services later without starting with distributed-system overhead.
- **Operational realism without overreach:** Redis/Kafka are deferred until the phase that needs async delivery/caching concerns.

## Consequences

### Positive
- Clear starting point for Phase 2.
- Transactional boundaries are easier to reason about.
- Test strategy can use JUnit 5 + Testcontainers against real PostgreSQL.

### Negative / tradeoffs
- A monolith can become tangled without boundary enforcement; this requires discipline and architectural tests.
- Some scaling patterns (independent deployment of consumers) are deferred.

## Follow-up actions

- Phase 2: create Maven wrapper/Spring Boot skeleton, Docker Compose for PostgreSQL, Flyway baseline, CI, and secret-handling conventions.
- Phase 3+: enforce module boundaries (ArchUnit/Spring Modulith) once code exists.
- Reconfirm current official docs for Spring Boot 4.1.x / library APIs before implementation.
