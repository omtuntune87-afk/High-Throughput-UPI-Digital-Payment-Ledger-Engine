package com.upiengine.ledger.outbox.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "ledger.kafka.enabled", havingValue = "true")
public class LedgerEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(LedgerEventConsumer.class);
    private final JdbcClient jdbc;
    private final Clock clock;
    private final JsonMapper json;
    private final KafkaTemplate<String, String> kafka;
    private final String dlqTopic;
    private final String consumerName;

    public LedgerEventConsumer(JdbcClient jdbc, Clock clock, JsonMapper json, KafkaTemplate<String, String> kafka,
            @Value("${ledger.kafka.dlq-topic:ledger.events.dlq}") String dlqTopic,
            @Value("${ledger.kafka.consumer-name:ledger-core}") String consumerName) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.json = json;
        this.kafka = kafka;
        this.dlqTopic = dlqTopic;
        this.consumerName = consumerName;
    }

    @KafkaListener(topics = "${ledger.kafka.topic:ledger.events}", groupId = "${ledger.kafka.consumer-group:ledger-engine}")
    @Transactional
    public void consume(String message) {
        try {
            JsonNode node = json.readTree(message);
            UUID eventId = UUID.fromString(node.get("eventId").asText());
            int inserted = jdbc.sql("""
                    INSERT INTO ledger.processed_events (consumer_name, event_id, processed_at)
                    VALUES (:name, :eventId, :now)
                    ON CONFLICT (consumer_name, event_id) DO NOTHING
                    """)
                    .param("name", consumerName)
                    .param("eventId", eventId)
                    .param("now", Timestamp.from(Instant.now(clock)))
                    .update();
            if (inserted == 0) {
                log.info("Idempotent skip for already-processed event consumer={} eventId={}", consumerName, eventId);
                return;
            }
            // Simulated processing: log/ack. Real side effects would be here.
            log.info("Consumed ledger event consumer={} eventId={} type={}", consumerName, eventId,
                    node.has("eventType") ? node.get("eventType").asText() : "unknown");
        } catch (Exception e) {
            log.error("Failed to process event, sending to DLQ: {}", e.toString());
            kafka.send(dlqTopic, message);
            // do not rethrow - we've DLQ'd (simulated). In real system we'd use error handler/retry.
        }
    }
}
