package com.upiengine.ledger.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class PostgresIntegrationTest {

    public static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("ledger")
            .withUsername("postgres")
            .withPassword("postgres")
            .withInitScript("db/test-init.sql");

    static {
        POSTGRES.start();
    }

    @Autowired
    protected JdbcClient jdbc;

    @DynamicPropertySource
    static void datasourceProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "ledger_app");
        registry.add("spring.datasource.password", () -> "ledger_app");
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", () -> "ledger_migrator");
        registry.add("spring.flyway.password", () -> "ledger_migrator");
        registry.add("ledger.security.jwt.secret", () -> "test-secret-test-secret-test-secret-32-bytes");
    }

    @Test
    void integrationTestsRunAsRestrictedLedgerAppRole() {
        String currentUser = jdbc.sql("SELECT current_user").query(String.class).single();
        assertThat(currentUser).isEqualTo("ledger_app");
    }

    @Test
    void restrictedRoleCannotDeleteTransactions() {
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM ledger.transactions WHERE id = gen_random_uuid()").update())
                .isInstanceOf(BadSqlGrammarException.class)
                .satisfies(ex -> {
                    Throwable root = ex;
                    while (root.getCause() != null) root = root.getCause();
                    assertThat(root.getMessage()).containsIgnoringCase("permission denied");
                });
    }

    protected void executeAsSuperuser(String sql) {
        try (var conn = java.sql.DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var st = conn.createStatement()) {
            st.executeUpdate(sql);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
