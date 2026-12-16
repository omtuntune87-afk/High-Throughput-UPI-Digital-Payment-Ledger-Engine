package com.upiengine.ledger.auth.service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.upiengine.ledger.security.SecurityProperties;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.stereotype.Component;

@Component
public class AuthRateLimiter {
    private final SecurityProperties properties;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public AuthRateLimiter(SecurityProperties properties) {
        this.properties = properties;
    }

    public boolean allow(String key) {
        if (!properties.rateLimit().enabled()) {
            return true;
        }
        return buckets.computeIfAbsent(key, k -> newBucket()).tryConsume(1);
    }

    private Bucket newBucket() {
        int perMinute = Math.max(1, properties.rateLimit().authRequestsPerMinute());
        Bandwidth limit = Bandwidth.builder()
                .capacity(perMinute)
                .refillGreedy(perMinute, Duration.ofMinutes(1))
                .build();
        return Bucket.builder().addLimit(limit).build();
    }
}
