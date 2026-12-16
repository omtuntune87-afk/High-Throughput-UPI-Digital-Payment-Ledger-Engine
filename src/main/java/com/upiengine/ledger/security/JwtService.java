package com.upiengine.ledger.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import javax.crypto.SecretKey;

import com.upiengine.ledger.security.SecurityProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

@Component
public class JwtService {

    private static final Duration MAX_ACCESS_TTL = Duration.ofMinutes(15);

    private final SecurityProperties properties;
    private final Clock clock;
    private final SecretKey key;

    public JwtService(SecurityProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        String secret = properties.jwt().secret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("ledger.security.jwt.secret (JWT_SECRET) is required");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("ledger.security.jwt.secret must be at least 32 bytes");
        }
        Duration ttl = properties.jwt().accessTokenTtl();
        if (ttl == null || ttl.isNegative() || ttl.isZero() || ttl.compareTo(MAX_ACCESS_TTL) > 0) {
            throw new IllegalStateException("ledger.security.jwt.access-token-ttl must be > 0 and <= PT15M");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
    }

    public String issueAccessToken(UUID userId, String email, List<String> roles) {
        Instant now = Instant.now(clock);
        Instant exp = now.plus(properties.jwt().accessTokenTtl());
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(properties.jwt().issuer())
                .audience().add(properties.jwt().audience()).and()
                .subject(userId.toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .claim("email", email)
                .claim("roles", roles)
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    public Claims parseAndValidate(String token) throws JwtException {
        return Jwts.parser()
                .verifyWith(key)
                .requireIssuer(properties.jwt().issuer())
                .requireAudience(properties.jwt().audience())
                .clock(() -> Date.from(Instant.now(clock)))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
