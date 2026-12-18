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
@ConditionalOnProperty(name = "ledger.kafka.enabled", havingValue = "false", matchIfMissing = true)
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private final OutboxService outbox;

    public OutboxPublisher(OutboxService outbox) {
        this.outbox = outbox;
    }

    @Scheduled(fixedDelayString = "${ledger.outbox.publish-delay-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxService.OutboxEvent> events = outbox.fetchUnpublished(50);
        for (OutboxService.OutboxEvent event : events) {
            // SIMULATED publisher: no Kafka configured, mark as published (logged delivery).
            log.info("SIMULATED outbox publish eventId={} type={} aggregate={}", event.id(), event.eventType(), event.aggregateId());
            outbox.markPublished(event.id());
        }
    }
}
