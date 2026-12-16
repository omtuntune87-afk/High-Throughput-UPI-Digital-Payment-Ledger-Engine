package com.upiengine.ledger.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import com.upiengine.ledger.security.SecurityProperties;
import org.junit.jupiter.api.Test;

class AuthRateLimiterTest {

    @Test
    void blocksAfterLimitAndCanBeDisabled() {
        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.Jwt("12345678901234567890123456789012", "iss", "aud", Duration.ofMinutes(15)),
                new SecurityProperties.Refresh(Duration.ofDays(7)),
                new SecurityProperties.Lockout(5, Duration.ofMinutes(15)),
                new SecurityProperties.RateLimit(true, 2, false));
        AuthRateLimiter limiter = new AuthRateLimiter(props);

        assertThat(limiter.allow("k")).isTrue();
        assertThat(limiter.allow("k")).isTrue();
        assertThat(limiter.allow("k")).isFalse();
        assertThat(limiter.allow("other")).isTrue();

        SecurityProperties disabled = new SecurityProperties(props.jwt(), props.refresh(), props.lockout(),
                new SecurityProperties.RateLimit(false, 1, false));
        AuthRateLimiter off = new AuthRateLimiter(disabled);
        assertThat(off.allow("k")).isTrue();
        assertThat(off.allow("k")).isTrue();
    }
}
