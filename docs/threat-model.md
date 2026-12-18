# Threat Model (SIMULATED)

**Scope:** Educational UPI-style payment/ledger engine. No real NPCI/UPI/bank integration, no real money movement.

## Assets
- User credentials (Argon2id hashes), JWT secret, refresh tokens (hashed).
- Ledger integrity (journals/lines/balances), idempotency records.
- PII-lite: email, VPA handle, masked display name.
- Audit/fraud/notification/outbox records.

## Trust boundaries
- Public client -> API (JWT auth).
- API -> PostgreSQL (separate migrator/app roles).
- API -> simulated external network/Kafka (optional, guarded).
- Admin endpoints (`/api/v1/admin/**`) require ROLE_ADMIN.

## Key threats and mitigations
| Threat | Mitigation | Status |
|---|---|---|
| Credential stuffing/bruteforce | Argon2id, login lockout, per-instance rate limit, identical login errors + dummy hash | IMPLEMENTED/TESTED |
| Token theft/replay | Short access JWT (<=15m), refresh token hash storage, rotation, reuse detection revokes family | IMPLEMENTED/TESTED |
| BOLA/IDOR on accounts/VPAs | Ownership checks; other user's account/VPA returns 404; VPA resolve requires auth and returns masked name only | IMPLEMENTED/TESTED |
| Double spend / race conditions | DB tx, SELECT ... FOR UPDATE in ascending account id order, idempotency key unique+hash+in-progress conflict, refund amount cap | IMPLEMENTED/TESTED |
| Ledger tampering/imbalance | Append-only journals, DB triggers for immutability/balanced entries, balance projection checks, reconciliation/integrity job | IMPLEMENTED/TESTED |
| SQL injection | Parameterized JdbcClient queries | IMPLEMENTED |
| Secret leakage | JWT secret from env (required, >=32 bytes), no secrets in logs/errors test, .env not committed | IMPLEMENTED/TESTED |
| Sensitive data in logs | No secrets/passwords/tokens logged; safe ApiError responses | IMPLEMENTED/TESTED |
| Abuse/fraud | Rule-based velocity/amount checks, hard-limit block, fraud alerts | IMPLEMENTED/TESTED (SIMULATED rules) |
| Stale duplicate events | Outbox; Kafka consumer dedupe via processed_events table | IMPLEMENTED/TESTED (mock Kafka) |

## Residual risks / out of scope
- No real KYC, device binding, UPI PIN, NPCI rails, or bank settlement.
- In-memory rate limit is per-instance only; distributed rate limiting would need Redis.
- No mTLS/service mesh, no field-level encryption, no HSM/KMS.
- Admin dashboard is minimal static page; production authz/audit hardening needed.
- Container images/deps may have CVEs; scans added in CI but not all findings auto-remediated.
