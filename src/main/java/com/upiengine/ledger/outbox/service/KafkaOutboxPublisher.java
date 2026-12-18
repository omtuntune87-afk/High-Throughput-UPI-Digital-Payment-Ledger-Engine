package com.upiengine.ledger.outbox.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "ledger.kafka.enabled", havingValue = "true")
public class KafkaOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(KafkaOutboxPublisher.class);
    private final OutboxService outbox;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;

    public KafkaOutboxPublisher(OutboxService outbox, KafkaTemplate<String, String> kafka,
            @Value("${ledger.kafka.topic:ledger.events}") String topic) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${ledger.outbox.publish-delay-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxService.OutboxEvent> events = outbox.fetchUnpublished(50);
        for (OutboxService.OutboxEvent event : events) {
            // key by aggregateId for ordering per aggregate
            kafka.send(topic, event.aggregateId().toString(), toEnvelope(event));
            outbox.markPublished(event.id());
            log.info("Published outbox event to Kafka id={} type={}", event.id(), event.eventType());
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
