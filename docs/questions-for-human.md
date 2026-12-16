# Questions / Decisions for Human (autonomous run)

This file records conservative decisions made without human input during the overnight autonomous run. Everything is SIMULATED.

## 2026-12-17 - Phase 3
- **Decision:** Self-registration creates only `ROLE_USER`. Register API accepts no role field; any extra fields are ignored by normal JSON binding and role is assigned server-side.
  - **Why:** Conservative for financial/security correctness; prevents privilege escalation.
- **Decision:** JWT secret is mandatory via `JWT_SECRET` env/config (>=32 bytes). No default committed; tests/CI set a test secret explicitly.
  - **Why:** Secret-in-code/default secret is unsafe; fail-fast is safer.
- **Decision:** Access token TTL capped at 15 minutes; refresh TTL default 7 days.
  - **Why:** Matches hardening rule; limits exposure window.
- **Decision:** VPA resolution endpoint requires authentication and returns only masked handle + status + id (no accountId/owner).
  - **Why:** Prevents account ownership enumeration while still allowing basic simulated resolution.
- **Decision:** Auth rate limiting is in-memory per instance and ignores `X-Forwarded-For` unless `AUTH_RATE_LIMIT_TRUST_XFF=true`.
  - **Why:** Avoids spoofable IP-based bypass; conservative default.
- **Decision:** Accounts may be `CUSTOMER` or `MERCHANT` only (self-created). No `SYSTEM`/`ADMIN` account type exposed.
  - **Why:** Least privilege; system accounts will be seeded/migrated when needed by ledger phases.
