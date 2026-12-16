package com.upiengine.ledger.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.upiengine.ledger.common.error.GlobalExceptionHandler;
import com.upiengine.ledger.common.web.CorrelationIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class NoSecretsInLogsTest {

    @Test
    void validationErrorsDoNotEchoSecretValues(CapturedOutput output) throws Exception {
        JsonMapper mapper = JsonMapper.builder().build();
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new SecretLeakProbeController())
                .setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC)))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .setValidator(validator)
                .addFilters(new CorrelationIdFilter())
                .build();

        String secretValue = "SuperSecretPassword!123";
        mockMvc.perform(post("/probe/echo")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + secretValue + "\"}"))
                .andExpect(status().isBadRequest());

        assertThat(output).doesNotContain(secretValue);
        assertThat(output).doesNotContain("test-secret");
        assertThat(output).doesNotContain("JWT_SECRET");
    }
}
