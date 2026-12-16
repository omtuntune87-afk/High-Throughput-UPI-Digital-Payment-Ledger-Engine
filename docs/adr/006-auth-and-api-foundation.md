# ADR 006 - Phase 3 auth and API foundation (SIMULATED)

- Status: Accepted
- Date: 2026-12-17

## Context
Phase 3 needs user identity, auth, accounts, and VPAs. The system remains a simulated educational project (no real NPCI/UPI/bank/KYC integration). Financial correctness rules still apply: no balance on accounts, no money movement in this phase.

## Decisions
- **Password hashing:** Argon2id via Spring Security `Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8()`. Plaintext passwords are never stored.
- **Access tokens:** JWT (JJWT), pinned to HS256, short-lived (default/configured 15 minutes, startup rejects > 15 minutes). Claims validated: `sub` (user id), `iss`, `aud`, `exp`, `iat`, `jti`, `roles`, `email`. Secret is required from `JWT_SECRET` env/config (min 32 bytes); app fails to start without it. No default secret committed.
- **Refresh tokens:** opaque random 512-bit tokens returned to client; only SHA-256 hash stored in `ledger.refresh_tokens`. Tokens belong to a family (`family_id`) for reuse detection.
- **Rotation/reuse:** refresh is atomic. The replacement token is inserted and the presented token is revoked with a conditional `UPDATE ... WHERE revoked_at IS NULL AND expires_at > now`; row-count must be 1. If the token was already revoked/rotated (reuse) or the conditional update loses a race, the entire family is revoked in a separate committed transaction and the request fails with `TOKEN_REUSED`. This gives exactly one success for concurrent refreshes of the same token.
- **Login/lockout:** failed logins increment counter; after configured max failures account is locked for configured duration. Successful login resets counter. Expired lock is cleared on next login attempt. Unknown-user login performs a dummy Argon2 verification and returns the same `INVALID_CREDENTIALS` message as wrong password to reduce user enumeration.
- **Rate limiting:** in-memory Bucket4j per client key per auth action. `X-Forwarded-For` is ignored unless `ledger.security.rate-limit.trust-forwarded-for=true` (default false). Limit is per application instance (documented); distributed limits deferred to Redis phase if needed.
- **Roles/registration:** DB roles are `ROLE_USER` and `ROLE_ADMIN`. Self-registration creates only `ROLE_USER`; there is no role field in the register API. Admin creation is out of scope for self-service.
- **Accounts/VPAs:** accounts are ownership records only (`CUSTOMER` or `MERCHANT`, INR only). No balance column exists. VPAs are normalized to lowercase, strictly validated (`name@provider`), case-insensitively unique, and owned through account ownership. VPA resolution returns masked handle only (no account owner details) to avoid leaking ownership.
- **API/docs:** versioned `/api/v1` endpoints; OpenAPI exposed via springdoc (`/v3/api-docs`, Swagger UI). Actuator remains health/info only.
- **Secrets/logging:** no passwords/tokens/secrets in logs or API errors; `GlobalExceptionHandler` returns safe `ApiError` responses.

## Consequences
- Single-node in-memory rate limiting is not globally consistent across instances; acceptable for Phase 3, must be revisited for multi-instance deployment.
- JWT revocation before expiry is not implemented (short TTL mitigates). Refresh-token revocation is enforced server-side.
- Accounts have no balance; ledger/balance projection arrives in Phase 4+.
