# Security Policy

## Scope
This repository is an educational **SIMULATED** project. It is **not** production-ready and has **no** real NPCI/UPI/bank integration.

## Reporting a vulnerability
Please do not open public issues for sensitive security reports.

- Use GitHub private vulnerability reporting if enabled for this repository.
- Otherwise contact the repository owner privately with: affected component, reproduction steps, impact, and suggested fix.

## Security notes
- No real money movement, no real PSP/bank calls.
- Secrets must not be committed; use `.env` locally (ignored).
- Dependency/container scans run in CI (Trivy). Findings should be fixed or explicitly ignored with justification and expiry in `.trivyignore`.
