package com.upiengine.ledger.account.domain;

import java.time.Instant;
import java.util.UUID;

public record Vpa(
        UUID id,
        UUID accountId,
        String handle,
        VpaStatus status,
        Instant createdAt,
        Instant updatedAt
) {}
