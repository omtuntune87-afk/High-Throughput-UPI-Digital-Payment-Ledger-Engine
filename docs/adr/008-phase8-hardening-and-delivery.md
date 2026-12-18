# ADR 008: Phase 8 Hardening and Delivery (SIMULATED)

- Status: Accepted (local)
- Date: 2026-12-18

## Context
Phase 8 requires runnable local packaging, backup/restore evidence, basic scans, threat model, diagrams, demo script, and honest README.

## Decisions
- Provide `Dockerfile` and `docker-compose.full.yml` for local full-stack run (app + Postgres). JWT secret is required via env (`JWT_SECRET`), no default committed.
- Keep observability as optional local compose (`docker-compose.observability.yml`) with Prometheus/Grafana.
- Add CI dependency/container scan workflow (`.github/workflows/security-scan.yml`) using Trivy filesystem scan; configured not to fail the educational build on findings but to upload/report them.
- Backup/restore drill uses `pg_dump`/`psql` against local Postgres and is recorded in `docs/backup-restore-drill.md`.
- Documentation is explicit that this is SIMULATED and not real UPI/NPCI/bank integration.

## Consequences
- Local/demo run is reproducible.
- Security scanning exists but is not a compliance claim.
- Production deployment controls remain out of scope.
