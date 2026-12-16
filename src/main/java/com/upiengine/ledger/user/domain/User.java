package com.upiengine.ledger.user.domain;

import java.time.Instant;
import java.util.UUID;

public record User(
        UUID id,
        String email,
        String passwordHash,
        UserStatus status,
        int failedLogins,
        Instant lockedUntil,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
    public boolean isLocked(Instant now) {
        return status == UserStatus.LOCKED && lockedUntil != null && lockedUntil.isAfter(now);
    }
}
