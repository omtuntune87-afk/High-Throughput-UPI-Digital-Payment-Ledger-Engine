package com.upiengine.ledger.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** The dev profile is the only place where API docs and Swagger UI are enabled. */
@AutoConfigureMockMvc
@ActiveProfiles({"test", "dev"})
class SpringDocDevEnabledIT extends PostgresIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void apiDocsAndSwaggerUiAreExposedInDevProfile() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
