package com.upiengine.ledger.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ledger.security")
public record SecurityProperties(
        Jwt jwt,
        Refresh refresh,
        Lockout lockout,
        RateLimit rateLimit
) {
    public record Jwt(String secret, String issuer, String audience, Duration accessTokenTtl) {}
    public record Refresh(Duration ttl) {}
    public record Lockout(int maxFailures, Duration duration) {}
    public record RateLimit(boolean enabled, int authRequestsPerMinute, boolean trustForwardedFor) {}
}
