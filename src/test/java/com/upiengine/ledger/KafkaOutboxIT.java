package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.UUID;

import com.upiengine.ledger.outbox.service.KafkaOutboxPublisher;
import com.upiengine.ledger.outbox.service.LedgerEventConsumer;
import com.upiengine.ledger.outbox.service.OutboxService;
import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;

@SpringBootTest(properties = {
        "ledger.kafka.enabled=true",
        "ledger.outbox.publisher.enabled=true",
        "ledger.scheduling.enabled=false",
        "ledger.ops.enabled=false",
        "ledger.recovery.enabled=false"
})
@org.springframework.test.context.ActiveProfiles("test")
@Import(KafkaOutboxIT.MockKafkaConfig.class)
class KafkaOutboxIT extends PostgresIntegrationTest {

    @TestConfiguration
    static class MockKafkaConfig {
        @Bean
        @Primary
        KafkaTemplate<String, String> kafkaTemplate() {
            return mock(KafkaTemplate.class);
        }
    }

    @Autowired OutboxService outbox;
    @Autowired JdbcClient jdbc;
    @Autowired KafkaOutboxPublisher publisher;
    @Autowired LedgerEventConsumer consumer;
    @Autowired KafkaTemplate<String, String> kafka;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM ledger.processed_events").update();
        jdbc.sql("DELETE FROM ledger.outbox_events").update();
        jdbc.sql("DELETE FROM ledger.notifications").update();
        jdbc.sql("DELETE FROM ledger.audit_logs").update();
        jdbc.sql("DELETE FROM ledger.fraud_alerts").update();
        jdbc.sql("DELETE FROM ledger.refunds").update();
        jdbc.sql("DELETE FROM ledger.transaction_status_history").update();
        jdbc.sql("DELETE FROM ledger.payment_requests").update();
        jdbc.sql("DELETE FROM ledger.transactions").update();
        jdbc.sql("DELETE FROM ledger.idempotency_records").update();
    }

    @Test
    void publisherMarksOutboxPublishedAndConsumerIsIdempotent() {
        UUID aggregateId = UUID.randomUUID();
        outbox.enqueue("TRANSACTION", aggregateId, "TRANSACTION_COMPLETED", "{\"transactionId\":\"" + aggregateId + "\"}");

        publisher.publishPending();

        Long published = jdbc.sql("SELECT COUNT(*) FROM ledger.outbox_events WHERE published_at IS NOT NULL").query(Long.class).single();
        assertThat(published).isEqualTo(1L);
        verify(kafka, atLeastOnce()).send(eq("ledger.events"), eq(aggregateId.toString()), anyString());

        // consume same envelope twice => only one processed_events row
        String envelope = "{\"eventId\":\"" + jdbc.sql("SELECT id FROM ledger.outbox_events LIMIT 1").query(UUID.class).single() + "\",\"aggregateType\":\"TRANSACTION\",\"aggregateId\":\"" + aggregateId + "\",\"eventType\":\"TRANSACTION_COMPLETED\",\"payload\":{\"transactionId\":\"" + aggregateId + "\"}}";
        consumer.consume(envelope);
        consumer.consume(envelope);

        Long processed = jdbc.sql("SELECT COUNT(*) FROM ledger.processed_events WHERE consumer_name='ledger-core'").query(Long.class).single();
        assertThat(processed).isEqualTo(1L);
    }

    @Test
    void malformedMessageGoesToDlq() {
        consumer.consume("not-json");
        verify(kafka, atLeastOnce()).send(eq("ledger.events.dlq"), eq("not-json"));
    }
}
