package com.upiengine.ledger.notification.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {
    private final JdbcClient jdbc;
    private final Clock clock;

    public NotificationService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void enqueue(UUID userId, UUID eventId, String channel, String message) {
        jdbc.sql("""
                INSERT INTO ledger.notifications (id,user_id,event_id,channel,message,status,created_at)
                VALUES (:id,:userId,:eventId,:channel,:message,'PENDING',:now)
                ON CONFLICT (user_id, event_id) DO NOTHING
                """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("eventId", eventId)
                .param("channel", channel)
                .param("message", message)
                .param("now", Timestamp.from(Instant.now(clock)))
                .update();
    }

    public int dispatchPending(int limit) {
        List<UUID> ids = jdbc.sql("SELECT id FROM ledger.notifications WHERE status='PENDING' ORDER BY created_at LIMIT :limit")
                .param("limit", limit)
                .query(UUID.class)
                .list();
        for (UUID id : ids) {
            jdbc.sql("UPDATE ledger.notifications SET status='SENT' WHERE id=:id AND status='PENDING'")
                    .param("id", id)
                    .update();
        }
        return ids.size();
    }
}
