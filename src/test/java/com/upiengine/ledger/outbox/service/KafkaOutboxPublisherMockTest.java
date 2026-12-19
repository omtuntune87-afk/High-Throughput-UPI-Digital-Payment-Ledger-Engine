package com.upiengine.ledger.outbox.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

/** Fast mock test: broker acknowledgement order and failure retry semantics. */
@Tag("fast")
class KafkaOutboxPublisherMockTest {

    private final OutboxService outbox = mock(OutboxService.class);
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final UUID eventId = UUID.randomUUID();
    private final UUID aggregateId = UUID.randomUUID();
    private final OutboxService.OutboxEvent event = new OutboxService.OutboxEvent(
            eventId, "TRANSACTION", aggregateId, "TRANSACTION_COMPLETED", "{\"ok\":true}");

    @Test
    void marksPublishedOnlyAfterBrokerAcknowledgement() throws Exception {
        when(outbox.fetchUnpublished(50)).thenReturn(List.of(event));
        CompletableFuture<SendResult<String, String>> ack = new CompletableFuture<>();
        ack.complete(mock(SendResult.class));
        when(kafka.send(eq("ledger.events"), eq(aggregateId.toString()), anyString())).thenReturn(ack);

        publisher(3000).publishPending();

        InOrder order = inOrder(kafka, outbox);
        order.verify(kafka).send(eq("ledger.events"), eq(aggregateId.toString()), anyString());
        order.verify(outbox).markPublished(eventId);
    }

    @Test
    void brokerFailureLeavesEventUnpublishedForRetry() throws Exception {
        when(outbox.fetchUnpublished(50)).thenReturn(List.of(event));
        CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new IllegalStateException("broker down"));
        when(kafka.send(eq("ledger.events"), eq(aggregateId.toString()), anyString())).thenReturn(failed);

        publisher(100).publishPending();

        verify(outbox, never()).markPublished(any());
    }

    private KafkaOutboxPublisher publisher(long timeoutMs) {
        return new KafkaOutboxPublisher(outbox, kafka, "ledger.events", timeoutMs);
    }
}
