# Contributing

This is an educational, **SIMULATED** UPI-style payment/ledger engine. No real NPCI/UPI/bank integration.

## Before changing code
- Read `docs/implementation-plan.md`, `docs/status.md`, and relevant ADRs in `docs/adr/`.
- Keep changes small and verified. Do not weaken or skip tests to make CI pass.
- Money must remain integer paise (`BIGINT`/`long`), never float/double.

## Local verification
```bash
./mvnw clean verify
```

Integration tests use Testcontainers and require Docker.

## Pull requests
- Describe the behavior change and risk.
- Include test evidence (command + result).
- Update `docs/status.md`/README when behavior or status changes.
- Do not add secrets, real credentials, or claims of production/compliance readiness.
