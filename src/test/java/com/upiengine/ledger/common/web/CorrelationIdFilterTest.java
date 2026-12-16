package com.upiengine.ledger.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class CorrelationIdFilterTest {

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
            .addFilters(new CorrelationIdFilter())
            .build();

    @Test
    void generatesCorrelationIdWhenMissing() throws Exception {
        mockMvc.perform(get("/test"))
                .andExpect(status().isOk())
                .andExpect(header().exists(CorrelationIdFilter.HEADER_NAME))
                .andExpect(result -> assertThat(result.getResponse().getHeader(CorrelationIdFilter.HEADER_NAME))
                        .matches("[0-9a-f\\-]{36}"));
    }

    @Test
    void propagatesValidCorrelationId() throws Exception {
        mockMvc.perform(get("/test").header(CorrelationIdFilter.HEADER_NAME, "req-123.abc"))
                .andExpect(status().isOk())
                .andExpect(header().string(CorrelationIdFilter.HEADER_NAME, "req-123.abc"));
    }

    @Test
    void rejectsUnsafeCorrelationIdAndGeneratesNewOne() throws Exception {
        mockMvc.perform(get("/test").header(CorrelationIdFilter.HEADER_NAME, "bad\nvalue\r\n"))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader(CorrelationIdFilter.HEADER_NAME))
                        .doesNotContain("\n")
                        .matches("[0-9a-f\\-]{36}"));
    }

    @Test
    void clearsMdcAfterRequest() throws Exception {
        mockMvc.perform(get("/test").header(CorrelationIdFilter.HEADER_NAME, "req-123"))
                .andExpect(status().isOk());
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }

    @RestController
    static class TestController {
        @GetMapping("/test")
        String test() {
            return MDC.get(CorrelationIdFilter.MDC_KEY);
        }
    }
}
