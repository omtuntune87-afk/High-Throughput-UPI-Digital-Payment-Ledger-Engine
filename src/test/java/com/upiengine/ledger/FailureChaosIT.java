package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.github.dockerjava.api.DockerClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

/**
 * SIMULATED chaos test: Postgres is stopped while a payment transaction holds a
 * balance lock. After restart the ledger reconciles and the same Idempotency-Key
 * produces exactly one result (no double spend).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Testcontainers
class FailureChaosIT {

    private static final String CHAOS_LABEL = "upi-ledger-chaos-postgres";

    static {
        // A previous interrupted run can leave a stopped container holding the fixed port.
        DockerClient client = DockerClientFactory.instance().client();
        client.listContainersCmd().withShowAll(true)
                .withLabelFilter(Map.of(CHAOS_LABEL, "true")).exec()
                .forEach(c -> client.removeContainerCmd(c.getId()).withForce(true).withRemoveVolumes(true).exec());
    }

    /** The fixed host port is required so Docker stop/start preserves the JDBC URL. */
    static final class FixedPortPostgres extends PostgreSQLContainer<FixedPortPostgres> {
        FixedPortPostgres(String image) {
            super(image);
            addFixedExposedPort(55432, 5432);
        }
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new FixedPortPostgres("postgres:16-alpine")
            .withLabel(CHAOS_LABEL, "true")
            .withDatabaseName("ledger")
            .withUsername("postgres")
            .withPassword("postgres")
            .withInitScript("db/test-init.sql");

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

    @Autowired MockMvc mockMvc;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    @Test
    void postgresRestartDuringInFlightPaymentReconcilesAndIdempotentRetrySucceeds() throws Exception {
        UserCtx payer = register("chaos-payer@example.com");
        UserCtx payee = register("chaos-payee@example.com");
        String payerAccount = createAccount(payer, "CUSTOMER");
        String payeeAccount = createAccount(payee, "CUSTOMER");
        createVpa(payee, payeeAccount, "chaos-payee@sim");
        fund(payer, payerAccount, 100_000, "chaos-fund");

        UUID payerLedger = jdbc.sql("""
                SELECT la.id FROM ledger.ledger_accounts la
                JOIN ledger.accounts a ON a.id = la.account_id
                WHERE a.id = ?::uuid
                """).param(payerAccount).query(UUID.class).single();

        String idemKey = "chaos-restart-idem";
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Exception firstFailure = null;
        try (Connection locker = connection(); Statement lockStmt = locker.createStatement()) {
            locker.setAutoCommit(false);
            // Hold the payer's balance row so the payment is genuinely in flight.
            try (PreparedStatement lock = locker.prepareStatement("""
                    SELECT balance FROM ledger.account_balances
                    WHERE ledger_account_id = ? FOR UPDATE
                    """)) {
                lock.setObject(1, payerLedger);
                try (ResultSet rs = lock.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                }
            }

            Future<MvcResult> inFlight = pool.submit(() -> postJsonNoAssert("/api/v1/payments/transfer",
                    Map.of("fromAccountId", payerAccount, "toVpa", "chaos-payee@sim", "amountPaise", 25_000),
                    payer.access, idemKey));

            assertThat(waitUntilPaymentIsBlocked()).as("payment must be in flight and waiting on the locked balance row")
                    .isTrue();

            stopContainerPreservingData();
            try {
                MvcResult result = inFlight.get(20, TimeUnit.SECONDS);
                assertThat(result.getResponse().getStatus()).as("in-flight payment cannot succeed with DB stopped")
                        .isGreaterThanOrEqualTo(500);
            } catch (Exception e) {
                // A dropped DB connection during MockMvc dispatch is a valid outcome.
                firstFailure = e;
            }
        } catch (Exception e) {
            // The locker connection is killed with the container; setup failures are not ignored.
            if (!(e instanceof java.sql.SQLException) || firstFailure == null) {
                throw e;
            }
        } finally {
            pool.shutdownNow();
            startContainerPreservingData();
        }

        awaitDatabaseReady();
        awaitApplicationJdbcReady();
        assertNoReconciliationMismatches();

        MvcResult retry = postJson("/api/v1/payments/transfer",
                Map.of("fromAccountId", payerAccount, "toVpa", "chaos-payee@sim", "amountPaise", 25_000),
                payer.access, idemKey, 201);
        Map body = read(retry);
        assertThat(body.get("status")).isEqualTo("SUCCESS");
        String txnId = (String) body.get("id");

        Long txnCount = jdbc.sql("SELECT COUNT(*) FROM ledger.transactions WHERE id = ?::uuid")
                .param(txnId).query(Long.class).single();
        assertThat(txnCount).isEqualTo(1L);

        Long journalCount = jdbc.sql("""
                SELECT COUNT(*) FROM ledger.journal_entries
                WHERE transaction_id = ?::uuid AND purpose = 'TRANSFER'
                """).param(txnId).query(Long.class).single();
        assertThat(journalCount).isEqualTo(1L);

        // Same key replay returns the stored result and does not move money again.
        MvcResult replay = postJson("/api/v1/payments/transfer",
                Map.of("fromAccountId", payerAccount, "toVpa", "chaos-payee@sim", "amountPaise", 25_000),
                payer.access, idemKey, 201);
        assertThat((String) read(replay).get("id")).isEqualTo(txnId);
        assertThat(getBalance(payer, payerAccount)).isEqualTo(75_000L);
        assertThat(getBalance(payee, payeeAccount)).isEqualTo(25_000L);
    }

    private Connection connection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), "ledger_app", "ledger_app");
    }

    // Docker stop/start on the same container keeps its data and its fixed published port.
    // Testcontainers stop/start would create a fresh container and lose the schema.
    private void stopContainerPreservingData() throws Exception {
        DockerClient client = DockerClientFactory.instance().client();
        String id = POSTGRES.getContainerId();
        if (!"exited".equals(client.inspectContainerCmd(id).exec().getState().getStatus())) {
            client.stopContainerCmd(id).exec();
        }
        for (int i = 0; i < 100; i++) {
            if ("exited".equals(client.inspectContainerCmd(id).exec().getState().getStatus())) {
                return;
            }
            Thread.sleep(100);
        }
        throw new IllegalStateException("Postgres container did not stop");
    }

    private void startContainerPreservingData() throws Exception {
        DockerClient client = DockerClientFactory.instance().client();
        String id = POSTGRES.getContainerId();
        for (int i = 0; i < 100; i++) {
            if ("running".equals(client.inspectContainerCmd(id).exec().getState().getStatus())) {
                return;
            }
            try {
                client.startContainerCmd(id).exec();
            } catch (com.github.dockerjava.api.exception.NotModifiedException ignored) {
                // Already starting/running; wait for the state poll below.
            }
            Thread.sleep(100);
        }
        throw new IllegalStateException("Postgres container did not start");
    }

    private void awaitDatabaseReady() throws Exception {
        Exception last = null;
        for (int i = 0; i < 100; i++) {
            try (Connection c = connection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT 1")) {
                if (rs.next()) {
                    return;
                }
            } catch (Exception e) {
                last = e;
                Thread.sleep(100);
            }
        }
        throw new IllegalStateException("Postgres did not become ready after restart at " + POSTGRES.getJdbcUrl(), last);
    }

    private void awaitApplicationJdbcReady() throws Exception {
        Exception last = null;
        for (int i = 0; i < 100; i++) {
            try {
                jdbc.sql("SELECT 1").query(Integer.class).single();
                return;
            } catch (Exception e) {
                last = e;
                Thread.sleep(100);
            }
        }
        throw new IllegalStateException("Application JDBC connection pool did not recover after restart", last);
    }

    private boolean waitUntilPaymentIsBlocked() throws Exception {
        for (int i = 0; i < 100; i++) {
            try (Connection c = connection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("""
                         SELECT COUNT(*) FROM pg_stat_activity
                         WHERE state = 'active' AND wait_event_type = 'Lock'
                         """)) {
                if (rs.next() && rs.getLong(1) > 0) {
                    return true;
                }
            }
            Thread.sleep(50);
        }
        return false;
    }

    private void assertNoReconciliationMismatches() {
        Long mismatches = jdbc.sql("""
                SELECT COUNT(*) FROM (
                    SELECT b.ledger_account_id
                    FROM ledger.account_balances b
                    JOIN ledger.ledger_accounts a ON a.id = b.ledger_account_id
                    LEFT JOIN ledger.journal_lines jl ON jl.ledger_account_id = b.ledger_account_id
                    GROUP BY b.ledger_account_id, b.balance, a.normal_side
                    HAVING b.balance <> COALESCE(SUM(CASE
                               WHEN a.normal_side = 'CREDIT' AND jl.direction = 'CREDIT' THEN jl.amount_paise
                               WHEN a.normal_side = 'CREDIT' AND jl.direction = 'DEBIT' THEN -jl.amount_paise
                               WHEN a.normal_side = 'DEBIT' AND jl.direction = 'DEBIT' THEN jl.amount_paise
                               WHEN a.normal_side = 'DEBIT' AND jl.direction = 'CREDIT' THEN -jl.amount_paise
                               ELSE 0 END), 0)
                ) t
                """).query(Long.class).single();
        assertThat(mismatches).isZero();
    }

    record UserCtx(String email, String access, UUID userId) {}

    private UserCtx register(String email) throws Exception {
        MvcResult reg = postJson("/api/v1/auth/register", Map.of("email", email, "password", "password-123"), null, null, 201);
        Map body = read(reg);
        Map user = (Map) body.get("user");
        return new UserCtx(email, (String) body.get("accessToken"), UUID.fromString((String) user.get("id")));
    }

    private String createAccount(UserCtx user, String type) throws Exception {
        MvcResult res = postJson("/api/v1/accounts", Map.of("accountType", type, "currency", "INR"), user.access, null, 201);
        return (String) read(res).get("id");
    }

    private void createVpa(UserCtx user, String accountId, String handle) throws Exception {
        postJson("/api/v1/accounts/" + accountId + "/vpas", Map.of("handle", handle), user.access, null, 201);
    }

    private void fund(UserCtx user, String accountId, long amountPaise, String idemKey) throws Exception {
        postJson("/api/v1/payments/fund", Map.of("accountId", accountId, "amountPaise", amountPaise), user.access, idemKey, 201);
    }

    private long getBalance(UserCtx user, String accountId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/accounts/" + accountId + "/balance")
                .header("Authorization", "Bearer " + user.access))
                .andReturn();
        return ((Number) read(res).get("balancePaise")).longValue();
    }

    private MvcResult postJson(String path, Map<String, Object> body, String token, String idemKey, int expectedStatus) throws Exception {
        var req = post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (idemKey != null) req.header("Idempotency-Key", idemKey);
        return mockMvc.perform(req).andExpect(status().is(expectedStatus)).andReturn();
    }

    private MvcResult postJsonNoAssert(String path, Map<String, Object> body, String token, String idemKey) throws Exception {
        var req = post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (idemKey != null) req.header("Idempotency-Key", idemKey);
        return mockMvc.perform(req).andReturn();
    }

    private Map read(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        if (content == null || content.isBlank()) return Map.of();
        return json.readValue(content, Map.class);
    }
}
