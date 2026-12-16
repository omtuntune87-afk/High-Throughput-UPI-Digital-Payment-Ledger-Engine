package com.upiengine.ledger.ledger.domain;

import java.util.UUID;

public record JournalLineCommand(UUID ledgerAccountId, EntryDirection direction, long amountPaise) {
    public JournalLineCommand {
        if (ledgerAccountId == null) throw new IllegalArgumentException("ledgerAccountId required");
        if (direction == null) throw new IllegalArgumentException("direction required");
        if (amountPaise <= 0) throw new IllegalArgumentException("amountPaise must be positive");
    }
}
