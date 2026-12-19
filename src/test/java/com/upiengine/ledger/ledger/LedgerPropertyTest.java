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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import com.upiengine.ledger.support.PostgresIntegrationTest;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.lifecycle.AfterContainer;
import org.flywaydb.core.Flyway;

/**
 * jqwik invariants for the simulated ledger.
 *
 * <p>Each try generates a mix of transfers (including a concurrent pair),
 * refunds bounded by the original transfer, and failed payments that must not
 * post a journal. All database work uses the same restricted ledger_app role
 * as the application. No real money or external rail is involved.</p>
 */
class LedgerPropertyTest {

    private static final ExecutorService EXECUTORS = Executors.newFixedThreadPool(4);

    static {
        System.setProperty("testcontainers.ryuk.disabled", "true");
        Flyway.configure()
                .dataSource(PostgresIntegrationTest.POSTGRES.getJdbcUrl(), "ledger_migrator", "ledger_migrator")
                .schemas("ledger")
                .defaultSchema("ledger")
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    @AfterContainer
    static void shutdownExecutors() {
        EXECUTORS.shutdownNow();
    }

    enum Kind { TRANSFER, REFUND, FAILED_PAYMENT }

    record Operation(Kind kind, long amountPaise, int fromIdx, int toIdx, int concurrentGroup, int sourceIndex) {}

    record PostedTransfer(UUID journalId, UUID fromAccount, UUID toAccount, long amountPaise) {}

    @Provide
    Arbitrary<List<Operation>> operations() {
        Arbitrary<Operation> random = Combinators.combine(
                Arbitraries.of(Kind.TRANSFER, Kind.REFUND, Kind.FAILED_PAYMENT),
                Arbitraries.longs().between(1, 5000),
                Arbitraries.integers().between(0, 2),
                Arbitraries.integers().between(0, 2))
                .as((kind, amount, from, to) -> new Operation(
                        kind,
                        kind == Kind.FAILED_PAYMENT ? 200_000L : amount,
                        from,
                        to == from ? (to + 1) % 3 : to,
                        -1,
                        0));

        return random.list().ofSize(1).map(extra -> {
            List<Operation> ops = new ArrayList<>();
            // Always include concurrent transfers, a refund, and a failed payment.
            ops.add(new Operation(Kind.TRANSFER, 1000, 0, 1, 1, 0));
            ops.add(new Operation(Kind.TRANSFER, 2000, 2, 0, 1, 1));
            ops.add(new Operation(Kind.REFUND, 500, 1, 0, -1, 0));
            ops.add(new Operation(Kind.FAILED_PAYMENT, 200_000, 0, 1, -1, -1));
            ops.addAll(extra);
            return ops;
        });
    }

    @Property(tries = 500)
    void mixedConcurrentOperationsPreserveLedgerInvariants(@ForAll("operations") List<Operation> operations)
            throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        List<UUID> wallets = createWallets(suffix);
        UUID systemCash = getSystemCash();
        try (Connection setup = conn()) {
            setup.setAutoCommit(false);
            // Wallet 1 is funded by the forced concurrent transfer from wallet 0.
            for (int i : List.of(0, 2)) {
                postJournal(setup, systemCash, wallets.get(i), 100_000, "FUNDING", null);
            }
            setup.commit();
        }

        Map<Integer, PostedTransfer> successfulTransfers = new ConcurrentHashMap<>();
        ConcurrentHashMap<Integer, AtomicLong> refundedPaise = new ConcurrentHashMap<>();

        List<Future<?>> concurrent = new ArrayList<>();
        for (Operation op : operations) {
            if (op.concurrentGroup() == 1) {
                concurrent.add(EXECUTORS.submit(() -> execute(op, wallets, successfulTransfers, refundedPaise)));
            }
        }
        for (Future<?> future : concurrent) {
            future.get();
        }
        for (Operation op : operations) {
            if (op.concurrentGroup() != 1) {
                execute(op, wallets, successfulTransfers, refundedPaise);
            }
        }

        try (Connection c = conn()) {
            assertNoRows(c, """
                    SELECT j.id FROM ledger.journal_entries j
                    JOIN ledger.journal_lines l ON l.journal_entry_id = j.id
                    WHERE EXISTS (SELECT 1 FROM ledger.journal_lines lw
                                  WHERE lw.journal_entry_id = j.id AND lw.ledger_account_id IN (?, ?, ?))
                    GROUP BY j.id
                    HAVING SUM(CASE WHEN l.direction='DEBIT' THEN l.amount_paise ELSE -l.amount_paise END) <> 0
                    """, "all journals must be balanced", wallets);

            assertNoRows(c, """
                    SELECT b.ledger_account_id, b.balance FROM ledger.account_balances b
                    JOIN ledger.ledger_accounts a ON a.id = b.ledger_account_id
                    WHERE a.allow_negative = false AND b.balance < 0
                      AND b.ledger_account_id IN (?, ?, ?)
                    """, "no customer balance may be negative", wallets);

            assertNoRows(c, """
                    SELECT b.ledger_account_id, b.balance AS projected,
                           COALESCE(SUM(CASE
                               WHEN a.normal_side='CREDIT' AND jl.direction='CREDIT' THEN jl.amount_paise
                               WHEN a.normal_side='CREDIT' AND jl.direction='DEBIT' THEN -jl.amount_paise
                               WHEN a.normal_side='DEBIT' AND jl.direction='DEBIT' THEN jl.amount_paise
                               WHEN a.normal_side='DEBIT' AND jl.direction='CREDIT' THEN -jl.amount_paise
                               ELSE 0 END), 0) AS computed
                    FROM ledger.account_balances b
                    JOIN ledger.ledger_accounts a ON a.id = b.ledger_account_id
                    LEFT JOIN ledger.journal_lines jl ON jl.ledger_account_id = b.ledger_account_id
                    WHERE b.ledger_account_id IN (?, ?, ?)
                    GROUP BY b.ledger_account_id, b.balance, a.normal_side
                    HAVING b.balance <> COALESCE(SUM(CASE
                               WHEN a.normal_side='CREDIT' AND jl.direction='CREDIT' THEN jl.amount_paise
                               WHEN a.normal_side='CREDIT' AND jl.direction='DEBIT' THEN -jl.amount_paise
                               WHEN a.normal_side='DEBIT' AND jl.direction='DEBIT' THEN jl.amount_paise
                               WHEN a.normal_side='DEBIT' AND jl.direction='CREDIT' THEN -jl.amount_paise
                               ELSE 0 END), 0)
                    """, "projection must equal the sum of entries", wallets);

            assertNoRows(c, """
                    SELECT id FROM ledger.journal_entries j
                    WHERE j.purpose='FAILED_PAYMENT'
                      AND EXISTS (SELECT 1 FROM ledger.journal_lines jl
                                  WHERE jl.journal_entry_id = j.id AND jl.ledger_account_id IN (?, ?, ?))
                    """, "failed payments must not post journals", wallets);

            assertNoRows(c, """
                    SELECT o.id
                    FROM ledger.journal_entries o
                    JOIN ledger.journal_lines ol ON ol.journal_entry_id = o.id AND ol.direction='DEBIT'
                    LEFT JOIN ledger.journal_entries r ON r.metadata->>'originalJournalId' = o.id::text
                    LEFT JOIN ledger.journal_lines rl ON rl.journal_entry_id = r.id AND rl.direction='DEBIT'
                    WHERE o.purpose = 'TRANSFER' AND ol.ledger_account_id IN (?, ?, ?)
                    GROUP BY o.id, ol.amount_paise
                    HAVING COALESCE(SUM(rl.amount_paise), 0) > ol.amount_paise
                    """, "refunds must not exceed the original transfer", wallets);
        }
    }

    private void execute(Operation op, List<UUID> wallets,
                         Map<Integer, PostedTransfer> successfulTransfers,
                         ConcurrentHashMap<Integer, AtomicLong> refundedPaise) {
        try {
            switch (op.kind()) {
                case TRANSFER -> {
                    UUID from = wallets.get(op.fromIdx());
                    UUID to = wallets.get(op.toIdx());
                    UUID journalId = postJournal(from, to, op.amountPaise(), "TRANSFER", null);
                    PostedTransfer posted = new PostedTransfer(journalId, from, to, op.amountPaise());
                    if (op.sourceIndex() >= 0) {
                        successfulTransfers.put(op.sourceIndex(), posted);
                    }
                }
                case REFUND -> {
                    PostedTransfer original = successfulTransfers.get(op.sourceIndex());
                    if (original == null) {
                        return;
                    }
                    AtomicLong used = refundedPaise.computeIfAbsent(op.sourceIndex(), ignored -> new AtomicLong());
                    long remaining = original.amountPaise() - used.get();
                    if (remaining <= 0) {
                        return;
                    }
                    long refundAmount = Math.min(op.amountPaise(), remaining);
                    used.addAndGet(refundAmount);
                    try {
                        postJournal(original.toAccount(), original.fromAccount(), refundAmount, "REFUND",
                                "{\"originalJournalId\":\"" + original.journalId() + "\"}");
                    } catch (Exception e) {
                        used.addAndGet(-refundAmount);
                    }
                }
                case FAILED_PAYMENT -> {
                    // Must fail: 200000 paise exceeds every wallet's starting balance.
                    try {
                        postJournal(wallets.get(op.fromIdx()), wallets.get(op.toIdx()), op.amountPaise(),
                                "FAILED_PAYMENT", null);
                    } catch (Exception expected) {
                        // Expected business/DB rejection; invariant below asserts no journal was posted.
                    }
                }
            }
        } catch (Exception ignored) {
            // Insufficient funds or a constraint failure is a valid outcome; invariants still apply.
        }
    }

    private void assertNoRows(Connection connection, String sql, String message, List<UUID> wallets) throws Exception {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < 3; i++) {
                ps.setObject(i + 1, wallets.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).as(message).isFalse();
            }
        }
    }

    private List<UUID> createWallets(String suffix) throws Exception {
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        try (Connection c = conn()) {
            for (int i = 0; i < ids.size(); i++) {
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO ledger.ledger_accounts
                            (id, account_id, code, account_type, normal_side, currency, allow_negative, status, created_at)
                        VALUES (?, NULL, ?, 'USER_WALLET', 'CREDIT', 'INR', false, 'ACTIVE', ?)
                        """)) {
                    ps.setObject(1, ids.get(i));
                    ps.setString(2, "prop-" + suffix + "-" + i);
                    ps.setTimestamp(3, Timestamp.from(Instant.now()));
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO ledger.account_balances
                            (ledger_account_id, balance, currency, version, updated_at)
                        VALUES (?, 0, 'INR', 0, ?)
                        """)) {
                    ps.setObject(1, ids.get(i));
                    ps.setTimestamp(2, Timestamp.from(Instant.now()));
                    ps.executeUpdate();
                }
            }
        }
        return ids;
    }

    private UUID getSystemCash() throws Exception {
        try (Connection c = conn();
             ResultSet rs = c.createStatement().executeQuery(
                     "SELECT id FROM ledger.ledger_accounts WHERE code='SYSTEM_CASH'")) {
            assertThat(rs.next()).as("seeded SYSTEM_CASH account").isTrue();
            return rs.getObject(1, UUID.class);
        }
    }

    private UUID postJournal(UUID debitAccount, UUID creditAccount, long amount, String purpose, String metadataJson)
            throws Exception {
        try (Connection c = conn()) {
            c.setAutoCommit(false);
            try {
                UUID journalId = postJournal(c, debitAccount, creditAccount, amount, purpose, metadataJson);
                c.commit();
                return journalId;
            } catch (Exception e) {
                c.rollback();
                throw e;
            }
        }
    }

    private UUID postJournal(Connection c, UUID debitAccount, UUID creditAccount, long amount,
                             String purpose, String metadataJson) throws Exception {
        UUID journalId = UUID.randomUUID();
        Instant now = Instant.now();
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO ledger.journal_entries
                    (id, transaction_id, purpose, currency, entry_count, posted_at, metadata)
                VALUES (?, NULL, ?, 'INR', 2, ?, CAST(? AS jsonb))
                """)) {
            ps.setObject(1, journalId);
            ps.setString(2, purpose);
            ps.setTimestamp(3, Timestamp.from(now));
            ps.setString(4, metadataJson);
            ps.executeUpdate();
        }
        insertLine(c, journalId, debitAccount, "DEBIT", amount, now);
        insertLine(c, journalId, creditAccount, "CREDIT", amount, now);

        List<UUID> lockedIds = new ArrayList<>(List.of(debitAccount, creditAccount));
        lockedIds.sort(Comparator.comparing(UUID::toString));
        for (UUID id : lockedIds) {
            applyBalanceDelta(c, id, debitAccount, creditAccount, amount, now);
        }
        return journalId;
    }

    private void insertLine(Connection c, UUID journalId, UUID accountId, String direction, long amount, Instant now)
            throws Exception {
        try (PreparedStatement ps = c.prepareStatement("""
                INSERT INTO ledger.journal_lines
                    (id, journal_entry_id, ledger_account_id, direction, amount_paise, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, journalId);
            ps.setObject(3, accountId);
            ps.setString(4, direction);
            ps.setLong(5, amount);
            ps.setTimestamp(6, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    private void applyBalanceDelta(Connection c, UUID accountId, UUID debitAccount, UUID creditAccount,
                                   long amount, Instant now) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT b.balance, b.version, a.normal_side, a.allow_negative
                FROM ledger.account_balances b
                JOIN ledger.ledger_accounts a ON a.id = b.ledger_account_id
                WHERE b.ledger_account_id = ? FOR UPDATE
                """)) {
            ps.setObject(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).as("balance row for " + accountId).isTrue();
                long balance = rs.getLong("balance");
                long version = rs.getLong("version");
                String normalSide = rs.getString("normal_side");
                boolean allowNegative = rs.getBoolean("allow_negative");
                long delta = 0;
                if (accountId.equals(debitAccount)) {
                    delta = Math.addExact(delta, "DEBIT".equals(normalSide) ? amount : -amount);
                }
                if (accountId.equals(creditAccount)) {
                    delta = Math.addExact(delta, "CREDIT".equals(normalSide) ? amount : -amount);
                }
                // HARDENING FAULT-INJECTION POINT (temporarily modified during the audit, then restored).
                long newBalance = Math.addExact(balance, delta);
                if (!allowNegative && newBalance < 0) {
                    throw new IllegalStateException("insufficient funds");
                }
                try (PreparedStatement update = c.prepareStatement("""
                        UPDATE ledger.account_balances
                        SET balance=?, version=version+1, updated_at=?
                        WHERE ledger_account_id=? AND version=?
                        """)) {
                    update.setLong(1, newBalance);
                    update.setTimestamp(2, Timestamp.from(now));
                    update.setObject(3, accountId);
                    update.setLong(4, version);
                    assertThat(update.executeUpdate()).as("optimistic balance update").isEqualTo(1);
                }
            }
        }
    }

    private Connection conn() throws Exception {
        return DriverManager.getConnection(
                PostgresIntegrationTest.POSTGRES.getJdbcUrl(), "ledger_app", "ledger_app");
    }
}
