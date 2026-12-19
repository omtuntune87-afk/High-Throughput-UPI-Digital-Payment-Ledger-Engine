package com.upiengine.ledger.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** All ITs run as the restricted ledger_app role; posted journals are append-only. */
class RestrictedLedgerRoleIT extends PostgresIntegrationTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    TransactionTemplate tx;

    @Test
    void integrationTestsUseTheRestrictedApplicationRole() {
        assertThat(jdbc.sql("SELECT current_user").query(String.class).single()).isEqualTo("ledger_app");
    }

    @Test
    void updateAndDeleteOnPostedJournalRowsAreRejected() {
        UUID journalId = postBalancedJournal();
        UUID lineId = jdbc.sql("SELECT id FROM ledger.journal_lines WHERE journal_entry_id = ? AND direction = 'DEBIT'")
                .param(journalId).query(UUID.class).single();

        assertThatThrownBy(() -> jdbc.sql("UPDATE ledger.journal_entries SET purpose = 'TAMPERED' WHERE id = ?")
                .param(journalId).update())
                .as("UPDATE on journal_entries must fail");

        assertThatThrownBy(() -> jdbc.sql("DELETE FROM ledger.journal_entries WHERE id = ?")
                .param(journalId).update())
                .as("DELETE on journal_entries must fail");

        assertThatThrownBy(() -> jdbc.sql("UPDATE ledger.journal_lines SET amount_paise = 1 WHERE id = ?")
                .param(lineId).update())
                .as("UPDATE on journal_lines must fail");

        assertThatThrownBy(() -> jdbc.sql("DELETE FROM ledger.journal_lines WHERE id = ?")
                .param(lineId).update())
                .as("DELETE on journal_lines must fail");
    }

    @Test
    void unbalancedJournalFailsAtCommit() {
        UUID journalId = UUID.randomUUID();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            jdbc.sql("""
                    INSERT INTO ledger.journal_entries
                        (id, transaction_id, purpose, currency, entry_count, posted_at)
                    VALUES (?, NULL, 'UNBALANCED_TEST', 'INR', 2, ?)
                    """)
                    .param(journalId).param(Timestamp.from(Instant.now())).update();
            insertLine(journalId, systemCash(), "DEBIT", 100);
            // No balancing credit line: deferred constraint fires at commit.
        })).as("unbalanced journal must fail at commit");

        Long count = jdbc.sql("SELECT COUNT(*) FROM ledger.journal_entries WHERE id = ?")
                .param(journalId).query(Long.class).single();
        assertThat(count).isZero();
    }

    private UUID systemCash() {
        return jdbc.sql("SELECT id FROM ledger.ledger_accounts WHERE code = 'SYSTEM_CASH'")
                .query(UUID.class).single();
    }

    private UUID postBalancedJournal() {
        UUID journalId = UUID.randomUUID();
        Instant now = Instant.now();
        tx.executeWithoutResult(status -> {
            jdbc.sql("""
                    INSERT INTO ledger.journal_entries
                        (id, transaction_id, purpose, currency, entry_count, posted_at)
                    VALUES (?, NULL, 'ROLE_TEST', 'INR', 2, ?)
                    """)
                    .param(journalId).param(Timestamp.from(now)).update();
            insertLine(journalId, systemCash(), "DEBIT", 100);
            insertLine(journalId, systemCash(), "CREDIT", 100);
        });
        return journalId;
    }

    private void insertLine(UUID journalId, UUID accountId, String direction, long amount) {
        jdbc.sql("""
                INSERT INTO ledger.journal_lines
                    (id, journal_entry_id, ledger_account_id, direction, amount_paise, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """)
                .param(UUID.randomUUID()).param(journalId).param(accountId)
                .param(direction).param(amount).param(Timestamp.from(Instant.now()))
                .update();
    }
}
