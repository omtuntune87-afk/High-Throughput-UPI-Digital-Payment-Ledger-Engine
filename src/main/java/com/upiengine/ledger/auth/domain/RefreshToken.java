package com.upiengine.ledger.auth.domain;

import java.time.Instant;
import java.util.UUID;

public record RefreshToken(
        UUID id,
        UUID userId,
        UUID familyId,
        String tokenHash,
        Instant issuedAt,
        Instant expiresAt,
        Instant revokedAt,
        UUID replacedByTokenId,
        Instant reuseDetectedAt
) {
    public boolean isRevoked() { return revokedAt != null; }
    public boolean isExpired(Instant now) { return !expiresAt.isAfter(now); }
    public boolean isActive(Instant now) { return revokedAt == null && expiresAt.isAfter(now); }
}
