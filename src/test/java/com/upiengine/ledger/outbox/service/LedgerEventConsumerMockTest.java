package com.upiengine.ledger.outbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Fast mock test: duplicate skip and malformed-message DLQ behaviour. */
@Tag("fast")
class LedgerEventConsumerMockTest {

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    JdbcClient jdbc;
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = org.mockito.Mockito.mock(KafkaTemplate.class);
    private final JsonMapper json = new JsonMapper();
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final String envelope = """
            {"eventId":"%s","aggregateType":"TRANSACTION","aggregateId":"%s",
             "eventType":"TRANSACTION_COMPLETED","payload":{}}
            """.formatted(UUID.randomUUID(), UUID.randomUUID()).replace("\n", " ");

    @Test
    void duplicateEventIsSkippedWithoutDlq() {
        MockitoAnnotations.openMocks(this);
        when(jdbc.sql(anyString()).param(anyString(), any())
                .param(anyString(), any()).param(anyString(), any()).update()).thenReturn(0);

        consumer().consume(envelope);

        verify(kafka, never()).send(anyString(), anyString());
    }

    @Test
    void malformedMessageGoesToDlq() {
        MockitoAnnotations.openMocks(this);
        when(jdbc.sql(anyString())).thenThrow(new IllegalStateException("invalid json"));

        consumer().consume("not-json");

        verify(kafka).send(eq("ledger.events.dlq"), eq("not-json"));
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
    }

    private LedgerEventConsumer consumer() {
        return new LedgerEventConsumer(jdbc, clock, json, kafka, "ledger.events.dlq", "ledger-core");
    }
}
