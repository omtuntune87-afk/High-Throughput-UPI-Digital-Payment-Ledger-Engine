package com.upiengine.ledger.outbox.service;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ledger.kafka.enabled", havingValue = "true")
public class KafkaOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(KafkaOutboxPublisher.class);
    private final OutboxService outbox;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;
    private final long publishTimeoutMs;

    public KafkaOutboxPublisher(OutboxService outbox, KafkaTemplate<String, String> kafka,
            @Value("${ledger.kafka.topic:ledger.events}") String topic,
            @Value("${ledger.kafka.publish-timeout-ms:3000}") long publishTimeoutMs) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.topic = topic;
        this.publishTimeoutMs = publishTimeoutMs;
    }

    /**
     * Broker I/O is deliberately outside any database transaction: we read pending rows,
     * wait for the broker acknowledgement, and only then mark the row published. A broker
     * failure leaves the row unpublished so the next run retries it (at-least-once).
     */
    @Scheduled(fixedDelayString = "${ledger.outbox.publish-delay-ms:1000}")
    public void publishPending() {
        List<OutboxService.OutboxEvent> events = outbox.fetchUnpublished(50);
        for (OutboxService.OutboxEvent event : events) {
            try {
                kafka.send(topic, event.aggregateId().toString(), toEnvelope(event))
                        .get(publishTimeoutMs, TimeUnit.MILLISECONDS);
                outbox.markPublished(event.id());
                log.info("Published outbox event to Kafka id={} type={}", event.id(), event.eventType());
            } catch (Exception e) {
                // No markPublished => the event remains in the outbox for retry.
                log.warn("Kafka publish failed for outbox event id={}, will retry: {}", event.id(), e.toString());
            }
        }
    }

    private String toEnvelope(OutboxService.OutboxEvent event) {
        return "{" +
                "\"eventId\":\"" + event.id() + "\"," +
                "\"aggregateType\":\"" + event.aggregateType() + "\"," +
                "\"aggregateId\":\"" + event.aggregateId() + "\"," +
                "\"eventType\":\"" + event.eventType() + "\"," +
                "\"payload\":" + (event.payload() == null ? "null" : event.payload()) +
                "}";
    }
}
