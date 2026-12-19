package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.github.dockerjava.api.DockerClient;
import com.upiengine.ledger.outbox.service.KafkaOutboxPublisher;
import com.upiengine.ledger.outbox.service.OutboxService;
import com.upiengine.ledger.support.PostgresIntegrationTest;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/** Real-broker outbox/consumer integration test (SIMULATED ledger events). */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration",
        "ledger.kafka.enabled=true",
        "ledger.outbox.publisher.enabled=true",
        "ledger.scheduling.enabled=false",
        "ledger.ops.enabled=false",
        "ledger.recovery.enabled=false",
        "ledger.kafka.publish-timeout-ms=2000",
        "ledger.kafka.consumer-group=ledger-engine-it"
})
@ActiveProfiles("test")
@Testcontainers
class KafkaOutboxIT extends PostgresIntegrationTest {

    static final class FixedPortKafka extends KafkaContainer {
        FixedPortKafka() {
            super("apache/kafka-native:3.8.0");
            addFixedExposedPort(59092, 9092);
        }
    }

    @Container
    static final KafkaContainer KAFKA = new FixedPortKafka();

    @DynamicPropertySource
    static void kafkaProps(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired OutboxService outbox;
    @Autowired JdbcClient jdbc;
    @Autowired KafkaOutboxPublisher publisher;
    @Autowired KafkaTemplate<String, String> kafka;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM ledger.processed_events").update();
        jdbc.sql("DELETE FROM ledger.outbox_events").update();
    }

    @Test
    void realBrokerPublishConsumeAndDuplicateAreIdempotent() throws Exception {
        UUID aggregateId = UUID.randomUUID();
        outbox.enqueue("TRANSACTION", aggregateId, "TRANSACTION_COMPLETED",
                "{\"transactionId\":\"" + aggregateId + "\"}");

        publisher.publishPending();

        assertThat(publishedCount()).isEqualTo(1L);
        awaitProcessedEvents(1);

        // A duplicate delivery (at-least-once Kafka) must not create a second processed_events row.
        String duplicate = envelope(aggregateId);
        kafka.send("ledger.events", aggregateId.toString(), duplicate).get(5, java.util.concurrent.TimeUnit.SECONDS);
        awaitProcessedEvents(1);
        assertThat(processedCount()).isEqualTo(1L);
    }

    @Test
    void malformedMessageGoesToRealDlq() throws Exception {
        kafka.send("ledger.events", "bad-key", "not-json").get(5, java.util.concurrent.TimeUnit.SECONDS);

        List<String> dlq = pollDlq(Duration.ofSeconds(10));
        assertThat(dlq).contains("not-json");
    }

    @Test
    void brokerRestartLeavesEventUnpublishedUntilPublisherRetries() throws Exception {
        UUID aggregateId = UUID.randomUUID();
        stopKafka();
        outbox.enqueue("TRANSACTION", aggregateId, "TRANSACTION_RETRY",
                "{\"transactionId\":\"" + aggregateId + "\"}");

        publisher.publishPending();
        assertThat(publishedCount()).isZero();

        startKafka();
        awaitKafkaReady();

        publisher.publishPending();
        assertThat(publishedCount()).isEqualTo(1L);
        awaitProcessedEvents(1);
    }

    private String envelope(UUID aggregateId) {
        UUID eventId = jdbc.sql("SELECT id FROM ledger.outbox_events LIMIT 1").query(UUID.class).single();
        return "{\"eventId\":\"" + eventId + "\",\"aggregateType\":\"TRANSACTION\",\"aggregateId\":\""
                + aggregateId + "\",\"eventType\":\"TRANSACTION_COMPLETED\",\"payload\":{}}";
    }

    private long publishedCount() {
        return jdbc.sql("SELECT COUNT(*) FROM ledger.outbox_events WHERE published_at IS NOT NULL")
                .query(Long.class).single();
    }

    private long processedCount() {
        return jdbc.sql("SELECT COUNT(*) FROM ledger.processed_events WHERE consumer_name='ledger-core'")
                .query(Long.class).single();
    }

    private void awaitProcessedEvents(long expected) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (processedCount() == expected) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(processedCount()).as("processed events").isEqualTo(expected);
    }

    private List<String> pollDlq(Duration timeout) {
        Map<String, Object> props = Map.of(
                CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlq-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of("ledger.events.dlq"));
            long deadline = System.currentTimeMillis() + timeout.toMillis();
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                if (!records.isEmpty()) {
                    List<String> values = new ArrayList<>();
                    records.records("ledger.events.dlq").forEach(r -> values.add(r.value()));
                    return values;
                }
            }
        }
        return List.of();
    }

    private void stopKafka() {
        DockerClient client = DockerClientFactory.instance().client();
        client.stopContainerCmd(KAFKA.getContainerId()).exec();
    }

    private void startKafka() {
        DockerClient client = DockerClientFactory.instance().client();
        client.startContainerCmd(KAFKA.getContainerId()).exec();
    }

    private void awaitKafkaReady() throws Exception {
        for (int i = 0; i < 100; i++) {
            try {
                kafka.send("ledger.events", "readiness", "{}")
                        .get(1, java.util.concurrent.TimeUnit.SECONDS);
                return;
            } catch (Exception ignored) {
                Thread.sleep(200);
            }
        }
        throw new IllegalStateException("Kafka did not become ready after restart");
    }
}
