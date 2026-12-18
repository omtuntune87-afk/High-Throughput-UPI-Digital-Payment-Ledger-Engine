package com.upiengine.ledger.outbox.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "ledger.outbox.publisher.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private final OutboxService outbox;
    private final boolean kafkaEnabled;

    public OutboxPublisher(OutboxService outbox,
            @Value("${ledger.kafka.enabled:false}") boolean kafkaEnabled) {
        this.outbox = outbox;
        this.kafkaEnabled = kafkaEnabled;
    }

    @Scheduled(fixedDelayString = "${ledger.outbox.publish-delay-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxService.OutboxEvent> events = outbox.fetchUnpublished(50);
        for (OutboxService.OutboxEvent event : events) {
            // SIMULATED publisher: when Kafka is disabled, mark as published (logged delivery).
            // When Kafka is enabled, a Kafka-backed publisher bean should be used instead.
            if (!kafkaEnabled) {
                log.info("SIMULATED outbox publish eventId={} type={} aggregate={}", event.id(), event.eventType(), event.aggregateId());
                outbox.markPublished(event.id());
            }
        }
    }
}
