package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.llm.LlmKafkaProperties;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import com.fasterxml.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class LlmOutboxDispatcherTest {

    private static final UUID EVENT_ID = UUID.fromString("ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581");

    @Mock
    private LlmOutboxRepository repository;
    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private LlmOutboxDispatcher dispatcher;
    private LlmOutboxEventEntity event;

    @BeforeEach
    void buildsTheDispatcher() {
        LlmKafkaProperties properties = new LlmKafkaProperties(true, "llm.events",
                "tema-05-practice-service-group", "tema-05-practice-service",
                Duration.ofSeconds(2), Duration.ofSeconds(10), Duration.ofSeconds(5),
                Duration.ofMinutes(5), 2, "llm.events.DLT", Duration.ofSeconds(1), 3);
        LlmOutboxDeliveryStateService deliveryStateService =
                new LlmOutboxDeliveryStateService(repository, properties);
        var policy = new TutorEvaluationDeliveryPolicy(new ObjectMapper(),
                new TutorEvaluationSnapshotProperties(false), new TutorEvaluationDeliveryProperties(false));
        dispatcher = new LlmOutboxDispatcher(repository, kafkaTemplate, properties, deliveryStateService,
                new TutorEvaluationDeliveryService(repository, policy));
        event = LlmOutboxEventEntity.builder()
                .id(EVENT_ID)
                .aggregateId("8be1f600-32c8-4526-8a9f-8f16982bc33c")
                .organizationId(UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b"))
                .eventType("ATTEMPT_CLOSED")
                .eventBody("{\"payload\":{\"transcript\":[{\"role\":\"tutor\",\"content\":\"Hint\"}]}}")
                .traceparent("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                .requestId("request-42")
                .status(LlmOutboxStatus.PENDING)
                .createdAt(Instant.parse("2026-09-27T12:00:00Z"))
                .nextAttemptAt(Instant.parse("2026-09-27T12:00:00Z"))
                .build();
        when(repository.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                eq(LlmOutboxStatus.PENDING), any(Instant.class)))
                .thenReturn(List.of(event));
        when(repository.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(event));
    }

    @Test
    void publishesAStringRecordWithTheMandatoryKeyAndHeaders() {
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch();

        ArgumentCaptor<ProducerRecord<String, String>> record = producerRecord();
        verify(kafkaTemplate).send(record.capture());
        assertThat(record.getValue().topic()).isEqualTo("llm.events");
        assertThat(record.getValue().key()).isEqualTo(event.getAggregateId());
        assertThat(record.getValue().value()).isEqualTo(event.getEventBody());
        assertThat(header(record.getValue(), "eventId")).isEqualTo(EVENT_ID.toString());
        assertThat(header(record.getValue(), "eventType")).isEqualTo("ATTEMPT_CLOSED");
        assertThat(header(record.getValue(), "organization_id"))
                .isEqualTo("9c4e2557-86bd-4a89-9676-24e581a9605b");
        assertThat(header(record.getValue(), "traceparent")).isEqualTo(event.getTraceparent());
        assertThat(header(record.getValue(), "X-Request-Id")).isEqualTo("request-42");
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.PUBLISHED);
        verify(repository).save(event);
    }

    @Test
    void takesTheOrganizationHeaderFromTheRowAndNotFromTheBody() {
        ReflectionTestUtils.setField(event, "eventBody",
                "{\"organization_id\":\"11111111-1111-4111-8111-111111111111\","
                        + "\"payload\":{\"transcript\":[{\"role\":\"tutor\",\"content\":\"Hint\"}]}}");
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch();

        ArgumentCaptor<ProducerRecord<String, String>> record = producerRecord();
        verify(kafkaTemplate).send(record.capture());
        assertThat(header(record.getValue(), "organization_id"))
                .isEqualTo("9c4e2557-86bd-4a89-9676-24e581a9605b");
    }

    @Test
    void doesNotSendAnEventWithoutOrganization() {
        ReflectionTestUtils.setField(event, "organizationId", null);

        dispatcher.dispatch();

        verifyNoInteractions(kafkaTemplate);
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
    }

    @Test
    void retainsTheSameEventForRetryWhenTheBrokerRejectsIt() {
        CompletableFuture<SendResult<String, String>> failure = new CompletableFuture<>();
        failure.completeExceptionally(new IllegalStateException("broker down"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(failure);

        dispatcher.dispatch();

        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
        assertThat(event.getAttempts()).isEqualTo(1);
        assertThat(event.getNextAttemptAt()).isAfter(Instant.now());
        assertThat(event.getId()).isEqualTo(EVENT_ID);
        verify(repository).save(event);
    }

    @Test
    void parksAnEventAfterTheBoundedRetryBudgetIsExhausted() {
        CompletableFuture<SendResult<String, String>> failure = new CompletableFuture<>();
        failure.completeExceptionally(new IllegalStateException("broker down"));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(failure);

        dispatcher.dispatch();
        org.springframework.test.util.ReflectionTestUtils.setField(event, "nextAttemptAt", Instant.EPOCH);
        dispatcher.dispatch();

        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.FAILED);
        assertThat(event.getAttempts()).isEqualTo(2);
        assertThat(event.getNextAttemptAt()).isNotNull();
        assertThat(event.getLastError()).contains("broker down");
    }

    @Test
    void neverSendsAnOldPendingEmptyChatAndDoesNotSpendBrokerRetries() {
        org.springframework.test.util.ReflectionTestUtils.setField(event, "eventBody",
                "{\"payload\":{\"transcript\":[]}}");
        dispatcher.dispatch();
        verifyNoInteractions(kafkaTemplate);
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.HELD);
        assertThat(event.getAttempts()).isZero();
        assertThat(event.getLastError()).isEqualTo("NO_USABLE_EVIDENCE");
        assertThat(event.getNextAttemptAt()).isAfter(Instant.now());
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<ProducerRecord<String, String>> producerRecord() {
        return ArgumentCaptor.forClass((Class<ProducerRecord<String, String>>) (Class<?>) ProducerRecord.class);
    }

    private String header(ProducerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }
}
