package com.upiengine.ledger.ledger.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.upiengine.ledger.ledger.domain.EntryDirection;
import com.upiengine.ledger.ledger.domain.LedgerAccount;
import com.upiengine.ledger.ledger.domain.LedgerAccountType;
import com.upiengine.ledger.ledger.domain.NormalSide;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class LedgerRepository {
    private final JdbcClient jdbc;

    public LedgerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<LedgerAccount> findAccountById(UUID id) {
        return jdbc.sql("SELECT * FROM ledger.ledger_accounts WHERE id=:id")
                .param("id", id)
                .query((rs, n) -> new LedgerAccount(
                        rs.getObject("id", UUID.class),
                        rs.getObject("account_id", UUID.class),
                        rs.getString("code"),
                        LedgerAccountType.valueOf(rs.getString("account_type")),
                        NormalSide.valueOf(rs.getString("normal_side")),
                        rs.getString("currency"),
                        rs.getBoolean("allow_negative"),
                        rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    public Optional<LedgerAccount> findAccountByUserAccountId(UUID accountId) {
        return jdbc.sql("SELECT * FROM ledger.ledger_accounts WHERE account_id=:accountId")
                .param("accountId", accountId)
                .query((rs, n) -> new LedgerAccount(
                        rs.getObject("id", UUID.class),
                        rs.getObject("account_id", UUID.class),
                        rs.getString("code"),
                        LedgerAccountType.valueOf(rs.getString("account_type")),
                        NormalSide.valueOf(rs.getString("normal_side")),
                        rs.getString("currency"),
                        rs.getBoolean("allow_negative"),
                        rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    public Optional<LedgerAccount> findAccountByCode(String code) {
        return jdbc.sql("SELECT * FROM ledger.ledger_accounts WHERE code=:code")
                .param("code", code)
                .query((rs, n) -> new LedgerAccount(
                        rs.getObject("id", UUID.class),
                        rs.getObject("account_id", UUID.class),
                        rs.getString("code"),
                        LedgerAccountType.valueOf(rs.getString("account_type")),
                        NormalSide.valueOf(rs.getString("normal_side")),
                        rs.getString("currency"),
                        rs.getBoolean("allow_negative"),
                        rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    public void insertLedgerAccount(LedgerAccount a) {
        jdbc.sql("""
                INSERT INTO ledger.ledger_accounts
                (id, account_id, code, account_type, normal_side, currency, allow_negative, status, created_at)
                VALUES (:id,:accountId,:code,:type,:normalSide,:currency,:allowNegative,:status,:createdAt)
                """)
                .param("id", a.id())
                .param("accountId", a.accountId())
                .param("code", a.code())
                .param("type", a.accountType().name())
                .param("normalSide", a.normalSide().name())
                .param("currency", a.currency())
                .param("allowNegative", a.allowNegative())
                .param("status", a.status())
                .param("createdAt", Timestamp.from(a.createdAt()))
                .update();
    }

    public void insertBalanceRow(UUID ledgerAccountId, Instant now) {
        jdbc.sql("""
                INSERT INTO ledger.account_balances (ledger_account_id, balance, currency, version, updated_at)
                VALUES (:id, 0, 'INR', 0, :now)
                ON CONFLICT (ledger_account_id) DO NOTHING
                """)
                .param("id", ledgerAccountId)
                .param("now", Timestamp.from(now))
                .update();
    }

    public void insertJournal(UUID id, UUID transactionId, String purpose, int entryCount, Instant postedAt, String metadataJson) {
        jdbc.sql("""
                INSERT INTO ledger.journal_entries (id, transaction_id, purpose, currency, entry_count, posted_at, metadata)
                VALUES (:id, :txId, :purpose, 'INR', :entryCount, :postedAt, CAST(:metadata AS jsonb))
                """)
                .param("id", id)
                .param("txId", transactionId)
                .param("purpose", purpose)
                .param("entryCount", entryCount)
                .param("postedAt", Timestamp.from(postedAt))
                .param("metadata", metadataJson)
                .update();
    }

    public void insertLine(UUID id, UUID journalId, UUID ledgerAccountId, EntryDirection direction, long amountPaise, Instant now) {
        jdbc.sql("""
                INSERT INTO ledger.journal_lines (id, journal_entry_id, ledger_account_id, direction, amount_paise, created_at)
                VALUES (:id,:journalId,:accountId,:direction,:amount,:createdAt)
                """)
                .param("id", id)
                .param("journalId", journalId)
                .param("accountId", ledgerAccountId)
                .param("direction", direction.name())
                .param("amount", amountPaise)
                .param("createdAt", Timestamp.from(now))
                .update();
    }

    /**
     * Locks balance rows in ascending account id order and returns their current state.
     */
    public List<BalanceRow> lockBalancesForUpdate(List<UUID> ledgerAccountIdsInAscendingOrder) {
        if (ledgerAccountIdsInAscendingOrder.isEmpty()) return List.of();
        // Build ordered list via VALUES join to preserve order while locking. Simpler: lock one by one in order.
        return ledgerAccountIdsInAscendingOrder.stream().map(this::lockBalance).toList();
    }

    private BalanceRow lockBalance(UUID ledgerAccountId) {
        return jdbc.sql("""
                SELECT b.ledger_account_id, b.balance, b.version, a.normal_side, a.allow_negative
                FROM ledger.account_balances b
                JOIN ledger.ledger_accounts a ON a.id = b.ledger_account_id
                WHERE b.ledger_account_id = :id
                FOR UPDATE OF b
                """)
                .param("id", ledgerAccountId)
                .query((rs, n) -> new BalanceRow(
                        rs.getObject("ledger_account_id", UUID.class),
                        rs.getLong("balance"),
                        rs.getLong("version"),
                        NormalSide.valueOf(rs.getString("normal_side")),
                        rs.getBoolean("allow_negative")))
                .single();
    }

    public void updateBalance(UUID ledgerAccountId, long newBalance, long expectedVersion, Instant now) {
        int updated = jdbc.sql("""
                UPDATE ledger.account_balances
                SET balance=:balance, version=version+1, updated_at=:now
                WHERE ledger_account_id=:id AND version=:expectedVersion
                """)
                .param("balance", newBalance)
                .param("now", Timestamp.from(now))
                .param("id", ledgerAccountId)
                .param("expectedVersion", expectedVersion)
                .update();
        if (updated != 1) {
            throw new IllegalStateException("Optimistic balance update failed for " + ledgerAccountId);
        }
    }

    public Optional<Long> getBalance(UUID ledgerAccountId) {
        return jdbc.sql("SELECT balance FROM ledger.account_balances WHERE ledger_account_id=:id")
                .param("id", ledgerAccountId)
                .query(Long.class)
                .optional();
    }

    public List<ReconciliationMismatch> findBalanceMismatches() {
        return jdbc.sql("""
                SELECT b.ledger_account_id,
                       b.balance AS projected_balance,
                       COALESCE(SUM(CASE
                           WHEN a.normal_side = 'CREDIT' AND jl.direction = 'CREDIT' THEN jl.amount_paise
                           WHEN a.normal_side = 'CREDIT' AND jl.direction = 'DEBIT' THEN -jl.amount_paise
                           WHEN a.normal_side = 'DEBIT' AND jl.direction = 'DEBIT' THEN jl.amount_paise
                           WHEN a.normal_side = 'DEBIT' AND jl.direction = 'CREDIT' THEN -jl.amount_paise
                           ELSE 0 END), 0) AS computed_balance
                FROM ledger.account_balances b
                JOIN ledger.ledger_accounts a ON a.id = b.ledger_account_id
                LEFT JOIN ledger.journal_lines jl ON jl.ledger_account_id = b.ledger_account_id
                GROUP BY b.ledger_account_id, b.balance
                HAVING b.balance <> COALESCE(SUM(CASE
                           WHEN a.normal_side = 'CREDIT' AND jl.direction = 'CREDIT' THEN jl.amount_paise
                           WHEN a.normal_side = 'CREDIT' AND jl.direction = 'DEBIT' THEN -jl.amount_paise
                           WHEN a.normal_side = 'DEBIT' AND jl.direction = 'DEBIT' THEN jl.amount_paise
                           WHEN a.normal_side = 'DEBIT' AND jl.direction = 'CREDIT' THEN -jl.amount_paise
                           ELSE 0 END), 0)
                """)
                .query((rs, n) -> new ReconciliationMismatch(
                        rs.getObject("ledger_account_id", UUID.class),
                        rs.getLong("projected_balance"),
                        rs.getLong("computed_balance")))
                .list();
    }

    public record BalanceRow(UUID ledgerAccountId, long balance, long version, NormalSide normalSide, boolean allowNegative) {}
    public record ReconciliationMismatch(UUID ledgerAccountId, long projectedBalance, long computedBalance) {}
}
