package com.upiengine.ledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.lifecycle.BeforeTry;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.PostgreSQLContainer;

class LedgerPropertyTest {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("ledger")
            .withUsername("postgres")
            .withPassword("postgres")
            .withInitScript("db/test-init.sql");

    static {
        System.setProperty("testcontainers.ryuk.disabled", "true");
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), "ledger_migrator", "ledger_migrator")
                .schemas("ledger")
                .defaultSchema("ledger")
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    @BeforeTry
    void clean() throws Exception {
        // Journals/lines are immutable by design; do not delete them.
        // Use fresh wallet accounts per try and only reset non-system balances if any leftovers exist.
        // (No-op: wallets are created uniquely per try.)
    }

    record Transfer(long amountPaise, int fromIdx, int toIdx) {}

    @Provide
    Arbitrary<List<Transfer>> transfers() {
        Arbitrary<Transfer> one = Combinators.combine(
                Arbitraries.longs().between(1, 5000),
                Arbitraries.integers().between(0, 2),
                Arbitraries.integers().between(0, 2)
        ).as((amt, from, to) -> new Transfer(amt, from, to == from ? (to + 1) % 3 : to));
        return one.list().ofMinSize(1).ofMaxSize(20);
    }

    @Property(tries = 25)
    void randomTransfersPreserveLedgerInvariants(@ForAll("transfers") List<Transfer> transfers) throws Exception {
        clean();
        List<UUID> wallets = new ArrayList<>();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        for (int i = 0; i < 3; i++) {
            wallets.add(createWallet("w" + suffix + i));
        }
        UUID systemCash = getSystemCash();

        // fund all wallets with enough
        for (UUID w : wallets) {
            postJournal(systemCash, w, 100000, "FUNDING");
        }

        for (Transfer t : transfers) {
            try {
                postJournal(wallets.get(t.fromIdx()), wallets.get(t.toIdx()), t.amountPaise(), "TRANSFER");
            } catch (Exception ignored) {
                // insufficient funds or constraint violation => must not break invariants
            }
        }

        try (Connection c = conn()) {
            // debits == credits per journal
            try (ResultSet rs = c.createStatement().executeQuery("""
                    SELECT j.id FROM ledger.journal_entries j
                    JOIN ledger.journal_lines l ON l.journal_entry_id=j.id
                    GROUP BY j.id
                    HAVING SUM(CASE WHEN l.direction='DEBIT' THEN l.amount_paise ELSE -l.amount_paise END) <> 0
                    """)) {
                assertThat(rs.next()).as("all journals must be balanced").isFalse();
            }

            // no negative balances for non-negative accounts
            try (ResultSet rs = c.createStatement().executeQuery("""
                    SELECT b.ledger_account_id, b.balance FROM ledger.account_balances b
                    JOIN ledger.ledger_accounts a ON a.id=b.ledger_account_id
                    WHERE a.allow_negative=false AND b.balance < 0
                    """)) {
                assertThat(rs.next()).as("no negative balances").isFalse();
            }

            // projection equals sum of entries
            try (ResultSet rs = c.createStatement().executeQuery("""
                    SELECT b.ledger_account_id, b.balance AS projected,
                           COALESCE(SUM(CASE
                               WHEN a.normal_side='CREDIT' AND jl.direction='CREDIT' THEN jl.amount_paise
                               WHEN a.normal_side='CREDIT' AND jl.direction='DEBIT' THEN -jl.amount_paise
                               WHEN a.normal_side='DEBIT' AND jl.direction='DEBIT' THEN jl.amount_paise
                               WHEN a.normal_side='DEBIT' AND jl.direction='CREDIT' THEN -jl.amount_paise
                               ELSE 0 END),0) AS computed
                    FROM ledger.account_balances b
                    JOIN ledger.ledger_accounts a ON a.id=b.ledger_account_id
                    LEFT JOIN ledger.journal_lines jl ON jl.ledger_account_id=b.ledger_account_id
                    GROUP BY b.ledger_account_id, b.balance, a.normal_side
                    HAVING b.balance <> COALESCE(SUM(CASE
                               WHEN a.normal_side='CREDIT' AND jl.direction='CREDIT' THEN jl.amount_paise
                               WHEN a.normal_side='CREDIT' AND jl.direction='DEBIT' THEN -jl.amount_paise
                               WHEN a.normal_side='DEBIT' AND jl.direction='DEBIT' THEN jl.amount_paise
                               WHEN a.normal_side='DEBIT' AND jl.direction='CREDIT' THEN -jl.amount_paise
                               ELSE 0 END),0)
                    """)) {
                assertThat(rs.next()).as("projection must equal sum of entries").isFalse();
            }
        }
    }

    private UUID createWallet(String code) throws Exception {
        UUID id = UUID.randomUUID();
        try (Connection c = conn()) {
            try (PreparedStatement ps = c.prepareStatement("""
                    INSERT INTO ledger.ledger_accounts (id,account_id,code,account_type,normal_side,currency,allow_negative,status,created_at)
                    VALUES (?,?,?,?,'CREDIT','INR',false,'ACTIVE',?)
                    """)) {
                ps.setObject(1, id);
                ps.setObject(2, null);
                ps.setString(3, code);
                ps.setString(4, "USER_WALLET");
                ps.setTimestamp(5, Timestamp.from(Instant.now()));
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO ledger.account_balances (ledger_account_id,balance,currency,version,updated_at) VALUES (?,0,'INR',0,?)")) {
                ps.setObject(1, id);
                ps.setTimestamp(2, Timestamp.from(Instant.now()));
                ps.executeUpdate();
            }
        }
        return id;
    }

    private UUID getSystemCash() throws Exception {
        try (Connection c = conn(); ResultSet rs = c.createStatement().executeQuery("SELECT id FROM ledger.ledger_accounts WHERE code='SYSTEM_CASH'")) {
            rs.next();
            return (UUID) rs.getObject(1);
        }
    }

    private void postJournal(UUID debitAccount, UUID creditAccount, long amount, String purpose) throws Exception {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                UUID journalId = UUID.randomUUID();
                Instant now = Instant.now();
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO ledger.journal_entries (id,transaction_id,purpose,currency,entry_count,posted_at,metadata) VALUES (?,?,?,'INR',2,?,null)")) {
                    ps.setObject(1, journalId);
                    ps.setObject(2, null);
                    ps.setString(3, purpose);
                    ps.setTimestamp(4, Timestamp.from(now));
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO ledger.journal_lines (id,journal_entry_id,ledger_account_id,direction,amount_paise,created_at) VALUES (?,?,?,?,?,?)")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, journalId);
                    ps.setObject(3, debitAccount);
                    ps.setString(4, "DEBIT");
                    ps.setLong(5, amount);
                    ps.setTimestamp(6, Timestamp.from(now));
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO ledger.journal_lines (id,journal_entry_id,ledger_account_id,direction,amount_paise,created_at) VALUES (?,?,?,?,?,?)")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, journalId);
                    ps.setObject(3, creditAccount);
                    ps.setString(4, "CREDIT");
                    ps.setLong(5, amount);
                    ps.setTimestamp(6, Timestamp.from(now));
                    ps.executeUpdate();
                }

                // lock in ascending order
                List<UUID> ids = new ArrayList<>(List.of(debitAccount, creditAccount));
                ids.sort(Comparator.comparing(UUID::toString));
                for (UUID id : ids) {
                    try (PreparedStatement ps = c.prepareStatement("""
                            SELECT b.balance, b.version, a.normal_side, a.allow_negative
                            FROM ledger.account_balances b JOIN ledger.ledger_accounts a ON a.id=b.ledger_account_id
                            WHERE b.ledger_account_id=? FOR UPDATE
                            """)) {
                        ps.setObject(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            long bal = rs.getLong("balance");
                            long ver = rs.getLong("version");
                            String normalSide = rs.getString("normal_side");
                            boolean allowNeg = rs.getBoolean("allow_negative");
                            long delta = 0;
                            if (id.equals(debitAccount)) {
                                delta += "DEBIT".equals(normalSide) ? amount : -amount;
                            }
                            if (id.equals(creditAccount)) {
                                delta += "CREDIT".equals(normalSide) ? amount : -amount;
                            }
                            long newBal = bal + delta;
                            if (!allowNeg && newBal < 0) {
                                throw new RuntimeException("insufficient");
                            }
                            try (PreparedStatement up = c.prepareStatement("UPDATE ledger.account_balances SET balance=?, version=version+1, updated_at=? WHERE ledger_account_id=? AND version=?")) {
                                up.setLong(1, newBal);
                                up.setTimestamp(2, Timestamp.from(now));
                                up.setObject(3, id);
                                up.setLong(4, ver);
                                up.executeUpdate();
                            }
                        }
                    }
                }
                c.commit();
            } catch (Exception e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private boolean isAllowNegative(Connection c, UUID id) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT allow_negative FROM ledger.ledger_accounts WHERE id=?")) {
            ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }

    private Connection conn() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), "postgres", "postgres");
    }
}
