package com.upiengine.ledger.account.domain;

import java.time.Instant;
import java.util.UUID;

public record Account(
        UUID id,
        UUID userId,
        AccountType accountType,
        AccountStatus status,
        String currency,
        Instant createdAt,
        Instant updatedAt,
        long version
) {}
