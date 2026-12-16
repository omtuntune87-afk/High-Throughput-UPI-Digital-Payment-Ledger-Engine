package com.upiengine.ledger.ledger.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.ledger.domain.EntryDirection;
import com.upiengine.ledger.ledger.domain.JournalLineCommand;
import com.upiengine.ledger.ledger.domain.LedgerAccount;
import com.upiengine.ledger.ledger.domain.LedgerAccountType;
import com.upiengine.ledger.ledger.domain.NormalSide;
import com.upiengine.ledger.ledger.repo.LedgerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerService {

    private final LedgerRepository ledger;
    private final Clock clock;

    public LedgerService(LedgerRepository ledger, Clock clock) {
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional
    public void ensureUserWalletLedgerAccount(UUID accountId) {
        if (ledger.findAccountByUserAccountId(accountId).isPresent()) {
            return;
        }
        Instant now = Instant.now(clock);
        UUID ledgerAccountId = UUID.randomUUID();
        String code = "WALLET_" + accountId.toString().replace("-", "");
        LedgerAccount account = new LedgerAccount(ledgerAccountId, accountId, code,
                LedgerAccountType.USER_WALLET, NormalSide.CREDIT, "INR", false, "ACTIVE", now);
        ledger.insertLedgerAccount(account);
        ledger.insertBalanceRow(ledgerAccountId, now);
    }

    @Transactional(readOnly = true)
    public long getBalanceForUserAccount(UUID accountId) {
        LedgerAccount la = ledger.findAccountByUserAccountId(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Ledger account not found"));
        return ledger.getBalance(la.id()).orElse(0L);
    }

    @Transactional(readOnly = true)
    public UUID getLedgerAccountIdForUserAccount(UUID accountId) {
        return ledger.findAccountByUserAccountId(accountId)
                .map(LedgerAccount::id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Ledger account not found"));
    }

    @Transactional(readOnly = true)
    public UUID getSystemAccountId(String code) {
        return ledger.findAccountByCode(code)
                .map(LedgerAccount::id)
                .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "System ledger account missing: " + code));
    }

    /**
     * Posts a balanced journal atomically. Locks affected balance rows in ascending ledger account id order.
     */
    @Transactional(noRollbackFor = com.upiengine.ledger.common.error.InsufficientFundsException.class)
    public UUID postJournal(UUID transactionId, String purpose, List<JournalLineCommand> lines, String metadataJson) {
        if (lines == null || lines.size() < 2) {
            throw new IllegalArgumentException("Journal must have at least 2 lines");
        }
        long debits = 0;
        long credits = 0;
        Map<UUID, Long> deltas = new HashMap<>();
        for (JournalLineCommand line : lines) {
            if (line.direction() == EntryDirection.DEBIT) {
                debits = Math.addExact(debits, line.amountPaise());
            } else {
                credits = Math.addExact(credits, line.amountPaise());
            }
        }
        if (debits != credits) {
            throw new IllegalArgumentException("Journal unbalanced: debits=" + debits + " credits=" + credits);
        }

        // Determine affected accounts in ascending UUID order (stable lock order).
        List<UUID> accountIds = lines.stream().map(JournalLineCommand::ledgerAccountId).distinct()
                .sorted(Comparator.comparing(UUID::toString))
                .toList();

        Instant now = Instant.now(clock);

        // Insert journal header + lines first? No - better lock balances first to serialize contenders, then write journal.
        // But trigger is deferrable on lines insert; we can insert header+lines then lock+update balances in same tx.
        // We'll lock balances first in ascending order to prevent deadlocks, then insert journal/lines, then apply deltas.
        List<LedgerRepository.BalanceRow> locked = ledger.lockBalancesForUpdate(accountIds);
        Map<UUID, LedgerRepository.BalanceRow> byId = new HashMap<>();
        for (LedgerRepository.BalanceRow row : locked) {
            byId.put(row.ledgerAccountId(), row);
        }

        // Compute deltas by normal side.
        for (JournalLineCommand line : lines) {
            LedgerRepository.BalanceRow row = byId.get(line.ledgerAccountId());
            if (row == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Ledger balance row not found");
            }
            long signed = signedDelta(row.normalSide(), line.direction(), line.amountPaise());
            deltas.merge(line.ledgerAccountId(), signed, Math::addExact);
        }

        // Validate and apply deltas.
        for (UUID accountId : accountIds) {
            long delta = deltas.getOrDefault(accountId, 0L);
            LedgerRepository.BalanceRow row = byId.get(accountId);
            long newBalance = Math.addExact(row.balance(), delta);
            if (!row.allowNegative() && newBalance < 0) {
                throw new com.upiengine.ledger.common.error.InsufficientFundsException("Insufficient funds");
            }
        }

        UUID journalId = UUID.randomUUID();
        ledger.insertJournal(journalId, transactionId, purpose, lines.size(), now, metadataJson);
        for (JournalLineCommand line : lines) {
            ledger.insertLine(UUID.randomUUID(), journalId, line.ledgerAccountId(), line.direction(), line.amountPaise(), now);
        }

        for (UUID accountId : accountIds) {
            long delta = deltas.getOrDefault(accountId, 0L);
            if (delta == 0L) continue;
            LedgerRepository.BalanceRow row = byId.get(accountId);
            long newBalance = Math.addExact(row.balance(), delta);
            ledger.updateBalance(accountId, newBalance, row.version(), now);
        }

        return journalId;
    }

    @Transactional(readOnly = true)
    public List<LedgerRepository.ReconciliationMismatch> findBalanceMismatches() {
        return ledger.findBalanceMismatches();
    }

    @Transactional(readOnly = true)
    public java.util.Optional<com.upiengine.ledger.ledger.domain.LedgerAccount> findLedgerAccountById(UUID ledgerAccountId) {
        return ledger.findAccountById(ledgerAccountId);
    }

    private long signedDelta(NormalSide normalSide, EntryDirection direction, long amountPaise) {
        boolean increases = (normalSide == NormalSide.CREDIT && direction == EntryDirection.CREDIT)
                || (normalSide == NormalSide.DEBIT && direction == EntryDirection.DEBIT);
        return increases ? amountPaise : Math.negateExact(amountPaise);
    }
}
