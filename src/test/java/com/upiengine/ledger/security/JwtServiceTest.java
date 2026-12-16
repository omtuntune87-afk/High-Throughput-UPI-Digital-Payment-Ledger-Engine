package com.upiengine.ledger.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.upiengine.ledger.security.SecurityProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private SecurityProperties props(String secret, Duration ttl) {
        return new SecurityProperties(
                new SecurityProperties.Jwt(secret, "issuer", "aud", ttl),
                new SecurityProperties.Refresh(Duration.ofDays(7)),
                new SecurityProperties.Lockout(5, Duration.ofMinutes(15)),
                new SecurityProperties.RateLimit(true, 20, false));
    }

    @Test
    void issuesAndValidatesToken() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC);
        JwtService service = new JwtService(props("12345678901234567890123456789012", Duration.ofMinutes(15)), clock);
        UUID userId = UUID.randomUUID();
        String token = service.issueAccessToken(userId, "a@b.com", List.of("ROLE_USER"));

        Claims claims = service.parseAndValidate(token);
        assertThat(claims.getSubject()).isEqualTo(userId.toString());
        assertThat(claims.getIssuer()).isEqualTo("issuer");
        assertThat(claims.getAudience()).contains("aud");
        assertThat(claims.get("email", String.class)).isEqualTo("a@b.com");
        @SuppressWarnings("unchecked")
        List<String> roles = (List<String>) claims.get("roles", List.class);
        assertThat(roles).containsExactly("ROLE_USER");
    }

    @Test
    void rejectsExpiredToken() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC);
        JwtService service = new JwtService(props("12345678901234567890123456789012", Duration.ofMinutes(5)), clock);
        String token = service.issueAccessToken(UUID.randomUUID(), "a@b.com", List.of("ROLE_USER"));

        Clock later = Clock.fixed(Instant.parse("2026-12-17T00:06:00Z"), ZoneOffset.UTC);
        JwtService laterService = new JwtService(props("12345678901234567890123456789012", Duration.ofMinutes(5)), later);
        assertThatThrownBy(() -> laterService.parseAndValidate(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsWrongAudience() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC);
        JwtService issuer = new JwtService(props("12345678901234567890123456789012", Duration.ofMinutes(5)), clock);
        String token = issuer.issueAccessToken(UUID.randomUUID(), "a@b.com", List.of("ROLE_USER"));

        SecurityProperties wrongAud = new SecurityProperties(
                new SecurityProperties.Jwt("12345678901234567890123456789012", "issuer", "other-aud", Duration.ofMinutes(5)),
                new SecurityProperties.Refresh(Duration.ofDays(7)),
                new SecurityProperties.Lockout(5, Duration.ofMinutes(15)),
                new SecurityProperties.RateLimit(true, 20, false));
        JwtService verifier = new JwtService(wrongAud, clock);
        assertThatThrownBy(() -> verifier.parseAndValidate(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsShortSecretAndLongTtl() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC);
        assertThatThrownBy(() -> new JwtService(props("short", Duration.ofMinutes(5)), clock))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService(props("12345678901234567890123456789012", Duration.ofMinutes(16)), clock))
                .isInstanceOf(IllegalStateException.class);
    }
}
