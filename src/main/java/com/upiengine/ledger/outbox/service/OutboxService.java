package com.upiengine.ledger.outbox.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class OutboxService {
    private final JdbcClient jdbc;
    private final Clock clock;

    public OutboxService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void enqueue(String aggregateType, UUID aggregateId, String eventType, String payloadJson) {
        jdbc.sql("""
                INSERT INTO ledger.outbox_events (id,aggregate_type,aggregate_id,event_type,payload,created_at,published_at)
                VALUES (:id,:aggType,:aggId,:eventType,CAST(:payload AS jsonb),:now,NULL)
                """)
                .param("id", UUID.randomUUID())
                .param("aggType", aggregateType)
                .param("aggId", aggregateId)
                .param("eventType", eventType)
                .param("payload", payloadJson)
                .param("now", Timestamp.from(Instant.now(clock)))
                .update();
    }

    public List<OutboxEvent> fetchUnpublished(int limit) {
        return jdbc.sql("""
                SELECT id, aggregate_type, aggregate_id, event_type, payload::text as payload
                FROM ledger.outbox_events
                WHERE published_at IS NULL
                ORDER BY created_at
                LIMIT :limit
                """)
                .param("limit", limit)
                .query((rs, n) -> new OutboxEvent(
                        rs.getObject("id", UUID.class),
                        rs.getString("aggregate_type"),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("payload")))
                .list();
    }

    public void markPublished(UUID id) {
        jdbc.sql("UPDATE ledger.outbox_events SET published_at=:now WHERE id=:id")
                .param("now", Timestamp.from(Instant.now(clock)))
                .param("id", id)
                .update();
    }

    public record OutboxEvent(UUID id, String aggregateType, UUID aggregateId, String eventType, String payload) {}
}
