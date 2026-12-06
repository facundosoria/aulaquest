package com.utn.socialnotifications.notifications.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import com.utn.socialnotifications.chat.moderation.repository.ModerationOutboxRepository;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

/** The request id and trace a published outbox event carries, taken from the logging context. */
class ModerationOutboxWorkerHeadersTest {

    private final ModerationOutboxClaimer claimer = mock(ModerationOutboxClaimer.class);
    private final ModerationOutboxRepository repository = mock(ModerationOutboxRepository.class);
    private KafkaTemplate<String, String> kafka;
    private ModerationOutboxWorker worker;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafka = mock(KafkaTemplate.class);
        worker = new ModerationOutboxWorker(claimer, repository, Optional.of(kafka), "chat.events", 3);
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(
                mock(SendResult.class)));
    }

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void theLoggingContextGivesTheRequestIdAndTheTrace() {
        MDC.put("request_id", "req-1");
        MDC.put("traceId", "abc");
        MDC.put("span_id", "def");

        final ProducerRecord<String, String> record = publish(event(UUID.randomUUID()));

        assertThat(header(record, "X-Request-Id")).isEqualTo("req-1");
        assertThat(header(record, "traceparent")).isEqualTo("00-abc-def-01");
    }

    @Test
    void aTraceWithoutSpanGetsTheDefaultSpan() {
        MDC.put("traceId", "abc");

        assertThat(header(publish(event(UUID.randomUUID())), "traceparent"))
                .isEqualTo("00-abc-0000000000000001-01");
    }

    @Test
    void aFullTraceparentIsKeptAsIs() {
        MDC.put("traceparent", "00-xyz-123-01");

        assertThat(header(publish(event(UUID.randomUUID())), "traceparent")).isEqualTo("00-xyz-123-01");
    }

    @Test
    void withoutAContextTheEventIdIsTheRequestIdAndANewTraceStarts() {
        final UUID eventId = UUID.randomUUID();

        final ProducerRecord<String, String> record = publish(event(eventId));

        assertThat(header(record, "X-Request-Id")).isEqualTo(eventId.toString());
        assertThat(header(record, "traceparent")).startsWith("00-").endsWith("-0000000000000001-01");
    }

    @Test
    void anEventWithoutIdStillGetsARequestId() {
        assertThat(header(publish(event(null)), "X-Request-Id")).isNotBlank();
    }

    @SuppressWarnings("unchecked")
    private ProducerRecord<String, String> publish(final ModerationOutboxEvent event) {
        when(claimer.claimDue()).thenReturn(List.of(event));
        worker.publishPendingEvents();
        final ArgumentCaptor<ProducerRecord<String, String>> record = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(record.capture());
        return record.getValue();
    }

    private static String header(final ProducerRecord<String, String> record, final String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private static ModerationOutboxEvent event(final UUID id) {
        return ModerationOutboxEvent.builder().eventId(id).aggregateType("ChatMessage").aggregateId("msg-1")
                .eventType("MODERATION_DECISION_REVERSED").payload("{}").status(OutboxStatus.PENDING).retryCount(0)
                .createdAt(OffsetDateTime.now()).build();
    }
}
