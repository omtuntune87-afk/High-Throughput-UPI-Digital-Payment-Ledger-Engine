package com.upiengine.ledger.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.upiengine.ledger.auth.service.AuthRateLimiter;
import com.upiengine.ledger.auth.service.AuthService;
import com.upiengine.ledger.auth.web.AuthDtos.AuthResponse;
import com.upiengine.ledger.common.error.GlobalExceptionHandler;
import com.upiengine.ledger.common.web.CorrelationIdFilter;
import com.upiengine.ledger.security.SecurityProperties;
import com.upiengine.ledger.user.web.UserDtos.UserResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class AuthControllerRateLimitTest {

    @Test
    void rateLimitsByRemoteAddrAndIgnoresForwardedForByDefault() throws Exception {
        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("12345678901234567890123456789012", "iss", "aud", Duration.ofMinutes(15)),
                new SecurityProperties.Refresh(Duration.ofDays(7)),
                new SecurityProperties.Lockout(5, Duration.ofMinutes(15)),
                new SecurityProperties.RateLimit(true, 2, false));
        AuthRateLimiter limiter = new AuthRateLimiter(props);
        AuthService authService = mock(AuthService.class);
        when(authService.login(any())).thenReturn(new AuthResponse("a", "Bearer", Instant.parse("2026-12-17T00:10:00Z"), "r",
                Instant.parse("2026-12-24T00:00:00Z"), new UserResponse(UUID.randomUUID(), "a@b.com", "ACTIVE", List.of("ROLE_USER"))));
        AuthController controller = new AuthController(authService, limiter, props);

        JsonMapper mapper = JsonMapper.builder().build();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC)))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .addFilters(new CorrelationIdFilter())
                .build();

        String body = "{\"email\":\"a@b.com\",\"password\":\"password-123\"}";
        // two allowed from same remote addr, third blocked even if XFF changes (XFF ignored)
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Forwarded-For", "1.2.3.4").with(r -> { r.setRemoteAddr("10.0.0.1"); return r; }))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Forwarded-For", "2.2.3.4").with(r -> { r.setRemoteAddr("10.0.0.1"); return r; }))
                .andExpect(status().isOk());
        var blocked = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Forwarded-For", "3.2.3.4").with(r -> { r.setRemoteAddr("10.0.0.1"); return r; }))
                .andExpect(status().isTooManyRequests())
                .andReturn();
        assertThat(blocked.getResponse().getContentAsString()).contains("RATE_LIMITED");
    }

    @Test
    void usesForwardedForOnlyWhenTrusted() throws Exception {
        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("12345678901234567890123456789012", "iss", "aud", Duration.ofMinutes(15)),
                new SecurityProperties.Refresh(Duration.ofDays(7)),
                new SecurityProperties.Lockout(5, Duration.ofMinutes(15)),
                new SecurityProperties.RateLimit(true, 1, true));
        AuthRateLimiter limiter = new AuthRateLimiter(props);
        AuthService authService = mock(AuthService.class);
        when(authService.login(any())).thenReturn(new AuthResponse("a", "Bearer", Instant.parse("2026-12-17T00:10:00Z"), "r",
                Instant.parse("2026-12-24T00:00:00Z"), new UserResponse(UUID.randomUUID(), "a@b.com", "ACTIVE", List.of("ROLE_USER"))));
        AuthController controller = new AuthController(authService, limiter, props);

        JsonMapper mapper = JsonMapper.builder().build();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC)))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .addFilters(new CorrelationIdFilter())
                .build();

        String body = "{\"email\":\"a@b.com\",\"password\":\"password-123\"}";
        // trusted XFF means different XFF values are different buckets
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Forwarded-For", "1.2.3.4").with(r -> { r.setRemoteAddr("10.0.0.1"); return r; }))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Forwarded-For", "9.9.9.9").with(r -> { r.setRemoteAddr("10.0.0.1"); return r; }))
                .andExpect(status().isOk());
    }
}
