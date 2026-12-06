package ar.edu.utn.frc.tup.p4.services.outbox;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.entities.IntegrationOutboxEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The relay must preserve the persisted wire contract and settle only after broker acknowledgement. */
@ExtendWith(MockitoExtension.class)
class OutboxKafkaRelayTest {

    @Mock
    private OutboxClaimService claims;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    @SuppressWarnings("unchecked")
    void publishesOriginalTopicKeyPayloadAndHeadersBeforeSettling() {
        IntegrationOutboxEvent event = event();
        when(claims.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        OutboxKafkaRelay relay = new OutboxKafkaRelay(claims, kafkaTemplate,
                new ObjectMapper(), new KafkaIntegrationProperties());

        relay.relayOnce();

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(sent.capture());
        assertEquals("courses.events", sent.getValue().topic());
        assertEquals("cohort-1", sent.getValue().key());
        assertEquals("{\"event_id\":\"event-1\"}", sent.getValue().value());
        assertArrayEquals("trace-1".getBytes(StandardCharsets.UTF_8),
                sent.getValue().headers().lastHeader("traceparent").value());
        verify(claims).published(event);
    }

    @Test
    @SuppressWarnings("unchecked")
    void reschedulesWhenKafkaDoesNotAcknowledge() {
        IntegrationOutboxEvent event = event();
        when(claims.claimDue()).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.<SendResult<String, String>>failedFuture(
                        new IllegalStateException("broker unavailable")));
        OutboxKafkaRelay relay = new OutboxKafkaRelay(claims, kafkaTemplate,
                new ObjectMapper(), new KafkaIntegrationProperties());

        relay.relayOnce();

        verify(claims).failed(event);
    }

    private IntegrationOutboxEvent event() {
        IntegrationOutboxEvent event = new IntegrationOutboxEvent();
        event.setId(UUID.randomUUID());
        event.setEventId(UUID.randomUUID());
        event.setTopic("courses.events");
        event.setMessageKey("cohort-1");
        event.setPayload("{\"event_id\":\"event-1\"}");
        event.setHeadersJson(new OutboxEventEnqueuer(null, new ObjectMapper())
                .encodeHeaders(Map.of("traceparent", "trace-1".getBytes(StandardCharsets.UTF_8))));
        return event;
    }
}
