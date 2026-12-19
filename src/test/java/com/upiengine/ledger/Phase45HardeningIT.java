package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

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
class Phase45HardeningIT extends PostgresIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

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
    }

    @Test
    void failedPaymentLeavesNoJournalNoEntriesAndNoBalanceChange() throws Exception {
        UserCtx payer = register("hf-payer@example.com");
        UserCtx payee = register("hf-payee@example.com");
        String payerAcc = createAccount(payer);
        String payeeAcc = createAccount(payee);
        createVpa(payee, payeeAcc, "hf-payee@sim");
        fund(payer, payerAcc, 1000, "fund-hf");

        long journalsBefore = count("SELECT COUNT(*) FROM ledger.journal_entries");
        long linesBefore = count("SELECT COUNT(*) FROM ledger.journal_lines");
        long payerBefore = getBalance(payer, payerAcc);
        long payeeBefore = getBalance(payee, payeeAcc);

        MvcResult res = postJsonNoAssert("/api/v1/payments/transfer",
                Map.of("fromAccountId", payerAcc, "toVpa", "hf-payee@sim", "amountPaise", 5000),
                payer.access, "hf-fail-1");
        assertThat(res.getResponse().getStatus()).isEqualTo(201);
        Map body = read(res);
        assertThat(body.get("status")).isEqualTo("FAILED");

        assertThat(getBalance(payer, payerAcc)).isEqualTo(payerBefore);
        assertThat(getBalance(payee, payeeAcc)).isEqualTo(payeeBefore);
        // No new journal/lines (business failure before posting)
        assertThat(count("SELECT COUNT(*) FROM ledger.journal_entries")).isEqualTo(journalsBefore);
        assertThat(count("SELECT COUNT(*) FROM ledger.journal_lines")).isEqualTo(linesBefore);
        // Txn exists as FAILED audit record
        assertThat(body.get("id")).isNotNull();
        assertThat(count("SELECT COUNT(*) FROM ledger.transactions WHERE status='FAILED'")).isEqualTo(1);
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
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

    private long getBalance(UserCtx user, String accountId) throws Exception {
        MvcResult res = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/accounts/" + accountId + "/balance")
                .header("Authorization", "Bearer " + user.access))
                .andExpect(status().isOk()).andReturn();
        Map body = read(res);
        return ((Number) body.get("balancePaise")).longValue();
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
