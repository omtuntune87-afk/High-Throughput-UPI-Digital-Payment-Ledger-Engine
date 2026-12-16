package com.upiengine.ledger.audit.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class AuditService {
    private final JdbcClient jdbc;
    private final Clock clock;

    public AuditService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void record(UUID actorUserId, String action, String targetType, UUID targetId, String correlationId, String metadataJson) {
        jdbc.sql("""
                INSERT INTO ledger.audit_logs (id,actor_user_id,action,target_type,target_id,correlation_id,metadata,created_at)
                VALUES (:id,:actor,:action,:targetType,:targetId,:corr,CAST(:meta AS jsonb),:now)
                """)
                .param("id", UUID.randomUUID())
                .param("actor", actorUserId)
                .param("action", action)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .param("corr", correlationId)
                .param("meta", metadataJson)
                .param("now", Timestamp.from(Instant.now(clock)))
                .update();
    }
}
