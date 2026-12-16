package com.upiengine.ledger.ledger.domain;

import java.time.Instant;
import java.util.UUID;

public record LedgerAccount(
        UUID id,
        UUID accountId,
        String code,
        LedgerAccountType accountType,
        NormalSide normalSide,
        String currency,
        boolean allowNegative,
        String status,
        Instant createdAt
) {}
