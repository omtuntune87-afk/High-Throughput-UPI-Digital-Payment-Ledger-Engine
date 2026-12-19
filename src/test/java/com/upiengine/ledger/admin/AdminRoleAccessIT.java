package com.upiengine.ledger.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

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
class AdminRoleAccessIT extends PostgresIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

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
    void nonAdminCannotAccessAdminEndpoints() throws Exception {
        MvcResult reg = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", "noadmin@example.com", "password", "password-123"))))
                .andExpect(status().isCreated()).andReturn();
        String token = (String) json.readValue(reg.getResponse().getContentAsString(), Map.class).get("accessToken");
        mockMvc.perform(get("/api/v1/admin/fraud-alerts").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
