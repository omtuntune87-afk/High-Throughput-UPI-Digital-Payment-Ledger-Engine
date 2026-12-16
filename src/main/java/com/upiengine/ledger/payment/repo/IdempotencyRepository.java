package com.upiengine.ledger.payment.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class IdempotencyRepository {
    private final JdbcClient jdbc;

    public IdempotencyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public int insertIfAbsent(UUID id, UUID userId, String idemKey, String requestHash, Instant now) {
        return jdbc.sql("""
                INSERT INTO ledger.idempotency_records (id, user_id, idem_key, request_hash, created_at)
                VALUES (:id,:userId,:idemKey,:requestHash,:now)
                ON CONFLICT (user_id, idem_key) DO NOTHING
                """)
                .param("id", id)
                .param("userId", userId)
                .param("idemKey", idemKey)
                .param("requestHash", requestHash)
                .param("now", Timestamp.from(now))
                .update();
    }

    public Optional<Record> findByUserAndKey(UUID userId, String idemKey) {
        return jdbc.sql("SELECT * FROM ledger.idempotency_records WHERE user_id=:userId AND idem_key=:key")
                .param("userId", userId)
                .param("key", idemKey)
                .query((rs, n) -> new Record(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("idem_key"),
                        rs.getString("request_hash"),
                        (Integer) rs.getObject("response_status"),
                        rs.getString("response_body"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant()))
                .optional();
    }

    public Optional<Record> findByUserAndKeyForUpdate(UUID userId, String idemKey) {
        return jdbc.sql("SELECT * FROM ledger.idempotency_records WHERE user_id=:userId AND idem_key=:key FOR UPDATE")
                .param("userId", userId)
                .param("key", idemKey)
                .query((rs, n) -> new Record(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("idem_key"),
                        rs.getString("request_hash"),
                        (Integer) rs.getObject("response_status"),
                        rs.getString("response_body"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant()))
                .optional();
    }

    public void storeResponse(UUID id, int status, String responseBody, Instant completedAt) {
        jdbc.sql("""
                UPDATE ledger.idempotency_records
                SET response_status=:status, response_body=CAST(:body AS jsonb), completed_at=:completedAt
                WHERE id=:id
                """)
                .param("status", status)
                .param("body", responseBody)
                .param("completedAt", Timestamp.from(completedAt))
                .param("id", id)
                .update();
    }

    public record Record(UUID id, UUID userId, String idemKey, String requestHash,
                         Integer responseStatus, String responseBody, Instant createdAt, Instant completedAt) {
        public boolean completed() { return completedAt != null && responseStatus != null && responseBody != null; }
    }
}
