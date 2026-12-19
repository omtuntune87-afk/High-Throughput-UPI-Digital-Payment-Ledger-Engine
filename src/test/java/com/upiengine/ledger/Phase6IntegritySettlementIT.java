package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import com.upiengine.ledger.notification.service.NotificationService;
import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

@AutoConfigureMockMvc
class Phase6IntegritySettlementIT extends PostgresIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired NotificationService notifications;

    record UserCtx(String email, String access, UUID userId) {}

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM ledger.outbox_events").update();
        jdbc.sql("DELETE FROM ledger.notifications").update();
        jdbc.sql("DELETE FROM ledger.audit_logs").update();
        jdbc.sql("DELETE FROM ledger.fraud_alerts").update();
        jdbc.sql("DELETE FROM ledger.processed_events").update();
        jdbc.sql("DELETE FROM ledger.refunds").update();
        jdbc.sql("DELETE FROM ledger.transaction_status_history").update();
        jdbc.sql("DELETE FROM ledger.payment_requests").update();
        executeAsSuperuser("DELETE FROM ledger.transactions");
        jdbc.sql("DELETE FROM ledger.idempotency_records").update();
        jdbc.sql("DELETE FROM ledger.account_balances WHERE ledger_account_id NOT IN (SELECT id FROM ledger.ledger_accounts WHERE code IN ('SYSTEM_CASH','SUSPENSE','MERCHANT_CLEARING'))").update();
        jdbc.sql("DELETE FROM ledger.ledger_accounts WHERE code NOT IN ('SYSTEM_CASH','SUSPENSE','MERCHANT_CLEARING') AND NOT EXISTS (SELECT 1 FROM ledger.journal_lines jl WHERE jl.ledger_account_id = ledger.ledger_accounts.id)").update();
        jdbc.sql("DELETE FROM ledger.vpas").update();
        jdbc.sql("DELETE FROM ledger.accounts a WHERE NOT EXISTS (SELECT 1 FROM ledger.ledger_accounts la WHERE la.account_id = a.id)").update();
        jdbc.sql("DELETE FROM ledger.refresh_tokens").update();
        jdbc.sql("DELETE FROM ledger.user_roles").update();
        jdbc.sql("DELETE FROM ledger.users u WHERE NOT EXISTS (SELECT 1 FROM ledger.accounts a WHERE a.user_id = u.id)").update();
        jdbc.sql("DELETE FROM ledger.settlement_batches").update();
    }

    @Test
    void settlementAndIntegrityEndpointsWorkAndNotificationsDispatch() throws Exception {
        UserCtx payer = register("ops1@example.com");
        UserCtx payee = register("ops2@example.com");
        String payerAcc = createAccount(payer);
        String payeeAcc = createAccount(payee);
        createVpa(payee, payeeAcc, "ops2@sim");
        fund(payer, payerAcc, 5000, "fund-ops");

        postJson("/api/v1/payments/transfer", Map.of("fromAccountId", payerAcc, "toVpa", "ops2@sim", "amountPaise", 2000), payer.access, "tx-ops", 201);

        // notifications were enqueued by service
        Long pending = jdbc.sql("SELECT COUNT(*) FROM ledger.notifications WHERE status='PENDING'").query(Long.class).single();
        assertThat(pending).isGreaterThan(0);
        int sent = notifications.dispatchPending(100);
        assertThat(sent).isGreaterThan(0);
        Long pendingAfter = jdbc.sql("SELECT COUNT(*) FROM ledger.notifications WHERE status='PENDING'").query(Long.class).single();
        assertThat(pendingAfter).isEqualTo(0);

        String adminToken = adminToken();
        MvcResult integrity = mockMvc.perform(get("/api/v1/admin/integrity/mismatches").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn();
        Map body = read(integrity);
        assertThat(body.get("ok")).isEqualTo(true);

        MvcResult settlement = mockMvc.perform(post("/api/v1/admin/settlement/run?date=2026-12-18").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn();
        Map s = read(settlement);
        assertThat(s.get("status")).isEqualTo("BALANCED");
        assertThat(((Number) s.get("totalDebits")).longValue()).isEqualTo(((Number) s.get("totalCredits")).longValue());

        // integrity detects manual corruption: corrupt with superuser/migrator-privileged connection,
        // then call the REAL production path (admin endpoint -> IntegrityService -> LedgerRepository.findBalanceMismatches).
        UUID someLedgerAccountId = jdbc.sql("SELECT ledger_account_id FROM ledger.account_balances WHERE balance > 0 LIMIT 1").query(UUID.class).single();
        try (var conn = superuserConnection(); var st = conn.createStatement()) {
            st.executeUpdate("UPDATE ledger.account_balances SET balance = balance + 1 WHERE ledger_account_id='" + someLedgerAccountId + "'");
        }
        MvcResult bad = mockMvc.perform(get("/api/v1/admin/integrity/mismatches").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn();
        Map badBody = read(bad);
        assertThat(badBody.get("ok")).isEqualTo(false);
        assertThat(((Number) badBody.get("count")).intValue()).isGreaterThan(0);
        // restore so shared test DB is not left corrupted
        try (var conn = superuserConnection(); var st = conn.createStatement()) {
            st.executeUpdate("UPDATE ledger.account_balances SET balance = balance - 1 WHERE ledger_account_id='" + someLedgerAccountId + "'");
        }
    }

    private java.sql.Connection superuserConnection() throws Exception {
        return java.sql.DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private UserCtx register(String email) throws Exception {
        MvcResult reg = postJson("/api/v1/auth/register", Map.of("email", email, "password", "password-123"), null, null, 201);
        Map body = read(reg);
        Map user = (Map) body.get("user");
        return new UserCtx(email, (String) body.get("accessToken"), UUID.fromString((String) user.get("id")));
    }

    private String createAccount(UserCtx user) throws Exception {
        MvcResult res = postJson("/api/v1/accounts", Map.of("accountType", "CUSTOMER", "currency", "INR"), user.access, null, 201);
        return (String) read(res).get("id");
    }

    private void createVpa(UserCtx user, String accountId, String handle) throws Exception {
        postJson("/api/v1/accounts/" + accountId + "/vpas", Map.of("handle", handle), user.access, null, 201);
    }

    private void fund(UserCtx user, String accountId, long amountPaise, String idemKey) throws Exception {
        postJson("/api/v1/payments/fund", Map.of("accountId", accountId, "amountPaise", amountPaise), user.access, idemKey, 201);
    }

    private MvcResult postJson(String path, Map<String, Object> body, String token, String idemKey, int expectedStatus) throws Exception {
        var req = post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (idemKey != null) req.header("Idempotency-Key", idemKey);
        return mockMvc.perform(req).andExpect(status().is(expectedStatus)).andReturn();
    }

    private Map read(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        if (content == null || content.isBlank()) return Map.of();
        return json.readValue(content, Map.class);
    }

    private String adminToken() throws Exception {
        String email = "admin-ops+" + UUID.randomUUID() + "@example.com";
        UserCtx u = register(email);
        jdbc.sql("INSERT INTO ledger.user_roles (user_id, role_id, granted_at) SELECT :uid, id, now() FROM ledger.roles WHERE name='ROLE_ADMIN' ON CONFLICT DO NOTHING")
                .param("uid", u.userId()).update();
        MvcResult login = postJson("/api/v1/auth/login", Map.of("email", email, "password", "password-123"), null, null, 200);
        return (String) read(login).get("accessToken");
    }
}
