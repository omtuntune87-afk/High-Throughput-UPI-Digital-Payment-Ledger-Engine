package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Phase 7 failure/chaos test (SIMULATED): DB connection killed mid-transaction => no partial commit.
 * This simulates a Postgres failure during an in-flight write.
 */
@Testcontainers(disabledWithoutDocker = true)
class FailureChaosIT {

    @Test
    void killedConnectionMidTransactionLeavesNoPartialLedgerWrite() throws Exception {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("ledger")
                .withUsername("postgres")
                .withPassword("postgres")) {
            postgres.start();
            try (Connection init = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 Statement st = init.createStatement()) {
                st.execute("DO $$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='ledger_migrator') THEN CREATE ROLE ledger_migrator LOGIN PASSWORD 'ledger_migrator'; END IF; END $$;");
                st.execute("DO $$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='ledger_app') THEN CREATE ROLE ledger_app LOGIN PASSWORD 'ledger_app'; END IF; END $$;");
            }

            Flyway.configure()
                    .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                    .locations("classpath:db/migration")
                    .schemas("ledger")
                    .createSchemas(true)
                    .load()
                    .migrate();

            UUID entryId = UUID.randomUUID();
            try (Connection conn = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 Connection admin = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
                conn.setAutoCommit(false);
                int pid;
                try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT pg_backend_pid()")) {
                    rs.next();
                    pid = rs.getInt(1);
                }
                try (Statement st = conn.createStatement()) {
                    st.execute("INSERT INTO ledger.journal_entries (id,transaction_id,purpose,currency,entry_count,posted_at,metadata) VALUES ('" + entryId + "', NULL, 'CHAOS', 'INR', 2, now(), NULL)");
                }
                // Kill the in-flight transaction connection (simulated mid-payment DB failure).
                try (Statement st = admin.createStatement()) {
                    st.execute("SELECT pg_terminate_backend(" + pid + ")");
                }
                assertThatThrownBy(conn::commit).isInstanceOf(Exception.class);
            }

            try (Connection conn2 = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 Statement st = conn2.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM ledger.journal_entries WHERE id = '" + entryId + "'")) {
                rs.next();
                assertThat(rs.getLong(1)).as("no partial journal row should survive killed transaction").isZero();
            }
        }
    }
}
