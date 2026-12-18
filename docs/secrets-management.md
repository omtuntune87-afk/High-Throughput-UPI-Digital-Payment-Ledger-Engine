# Secrets Management (SIMULATED)

- `JWT_SECRET` is required (>=32 bytes) via environment variable; app fails startup if missing/weak.
- DB passwords supplied via env/compose vars; no production secrets committed.
- `.env` is ignored by git.
- Logs/errors must not contain passwords, tokens, or secrets (tested).
- Local/dev defaults in compose are for SIMULATED local use only; production would use a secret manager/KMS and rotated credentials.
