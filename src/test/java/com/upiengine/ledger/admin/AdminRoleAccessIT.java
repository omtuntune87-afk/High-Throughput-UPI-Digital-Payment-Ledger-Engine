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
        jdbc.sql("DELETE FROM ledger.refresh_tokens").update();
        jdbc.sql("DELETE FROM ledger.user_roles").update();
        jdbc.sql("DELETE FROM ledger.users").update();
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
