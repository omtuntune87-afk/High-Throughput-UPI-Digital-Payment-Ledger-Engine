# Phase 3 - Users, Auth, Accounts, VPAs

Status: IN PROGRESS (started 2026-12-16)

## Objective
Implement identity/access and account primitives on top of Phase 2 foundation: users, roles, Argon2id password hashing, JWT access tokens, refresh-token rotation with reuse detection, login lockout, rate limiting, accounts, VPAs, versioned `/api/v1` APIs, and OpenAPI.

## Design decisions (ADR 006)
- Password hashing: Argon2id via Spring Security `Argon2PasswordEncoder` (no plaintext/weak hash).
- Access token: short-lived JWT (signed, HMAC-SHA256) containing `sub` (user id), roles, `jti`, `iat`, `exp`. Secret from env (`JWT_SECRET`), never hardcoded.
- Refresh token: opaque random token returned to client; only SHA-256 hash stored in DB. Stored as `refresh_tokens` rows with family id, user id, expiry, revoked/used metadata.
- Rotation: every successful refresh issues new refresh token and revokes the presented token. Reuse of a revoked/rotated token revokes the entire token family (reuse detection) and forces re-auth.
- Lockout: increment failed login counter per user; lock account for configured window after N failures; successful login resets counter.
- Rate limiting: in-memory Bucket4j per IP + per principal for auth endpoints (Phase 3, single-node). Redis-ready design deferred; limits configured by properties.
- Roles: `ROLE_USER`, `ROLE_ADMIN` in DB; method/endpoint security enforces role + ownership checks.
- Accounts/VPAs: user-owned accounts with status/currency (INR default per plan) and VPA mapping (`handle@sim`). All money amounts remain paise BIGINT in future phases; Phase 3 stores no balances moved by payments.
- API: `/api/v1/...` versioned paths. OpenAPI via springdoc.
- No real external identity/KYC/UPI integration.

## Files (planned)
- `pom.xml` (add security, jjwt/spring-jose, springdoc, bucket4j)
- `src/main/resources/db/migration/V2__users_auth_accounts.sql`
- domain/repo/service/controller packages under `com.upiengine.ledger.{user,auth,account}`
- security config/filter/JWT service
- DTOs + validation
- tests: password/hash, JWT, refresh rotation/reuse, lockout, rate limit, auth/account/VPA integration (Testcontainers), security/ownership tests
- `docs/adr/006-auth-and-api-foundation.md`
- status/README updates

## Tests / verification
- Unit: Argon2 password encoding/verification; JWT issue/parse/expiry; refresh token hash/rotation logic.
- Integration (Testcontainers): register/login/refresh/logout flows; refresh reuse revokes family; lockout after repeated failures; rate limit returns 429; account/VPA ownership enforcement; OpenAPI endpoint available.
- `./mvnw verify` passes.
- Smoke curls for auth/account/VPA flows.
- CI green.

## Done when
- All above implemented with tests.
- `./mvnw verify` passes and CI green.
- docs/status updated with real evidence.
