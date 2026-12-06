package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.llm.LlmKafkaProperties;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;
import com.fasterxml.jackson.databind.ObjectMapper;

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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Resilience of the outbox publisher against a misbehaving broker or database: one bad row must not
 * stop the others, a send that never answers must be cut by the send timeout, and a redelivery must
 * carry the same event id so the consumer can drop duplicates.
 */
@ExtendWith(MockitoExtension.class)
class LlmOutboxDispatcherBrokerFaultTest {

    private static final String BODY = "{\"payload\":{\"transcript\":[{\"role\":\"tutor\",\"content\":\"Hint\"}]}}";

    private static final Duration SEND_TIMEOUT = Duration.ofMillis(300);

    @Mock
    private LlmOutboxRepository repository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private LlmOutboxDispatcher dispatcher;

    @BeforeEach
    void buildsTheDispatcher() {
        LlmKafkaProperties properties = new LlmKafkaProperties(true, "llm.events", "group", "producer",
                Duration.ofSeconds(2), SEND_TIMEOUT, Duration.ofSeconds(5), Duration.ofMinutes(5), 3,
                "llm.events.DLT", Duration.ofSeconds(1), 3);
        var policy = new TutorEvaluationDeliveryPolicy(new ObjectMapper(),
                new TutorEvaluationSnapshotProperties(false), new TutorEvaluationDeliveryProperties(false));
        dispatcher = new LlmOutboxDispatcher(repository, kafkaTemplate, properties,
                new LlmOutboxDeliveryStateService(repository, properties),
                new TutorEvaluationDeliveryService(repository, policy));
    }

    @Test
    void aRowTheBrokerRejectsDoesNotStopTheRestOfTheBatch() {
        LlmOutboxEventEntity rejected = row("a-rejected");
        LlmOutboxEventEntity accepted = row("b-accepted");
        queue(rejected, accepted);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenAnswer(call -> {
            ProducerRecord<String, String> record = call.getArgument(0);
            return "a-rejected".equals(record.key()) ? failed(new TimeoutException("broker down"))
                    : CompletableFuture.completedFuture(null);
        });

        dispatcher.dispatch();

        assertThat(rejected.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
        assertThat(rejected.getAttempts()).isEqualTo(1);
        assertThat(rejected.getLastError()).contains("broker down");
        assertThat(accepted.getStatus()).isEqualTo(LlmOutboxStatus.PUBLISHED);
    }

    @Test
    void aSendThatThrowsSynchronouslyIsCountedAsAFailedAttempt() {
        LlmOutboxEventEntity first = row("a");
        LlmOutboxEventEntity second = row("b");
        queue(first, second);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenThrow(new IllegalStateException("producer is closed"))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch();

        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(first.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
        assertThat(second.getStatus()).isEqualTo(LlmOutboxStatus.PUBLISHED);
    }

    @Test
    void aSendThatNeverAnswersIsCutAtTheSendTimeoutInsteadOfBlockingTheDispatcher() {
        LlmOutboxEventEntity stuck = row("a");
        queue(stuck);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        long started = System.nanoTime();
        dispatcher.dispatch();

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
        assertThat(stuck.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
        assertThat(stuck.getAttempts()).isEqualTo(1);
        assertThat(stuck.getNextAttemptAt()).isAfter(Instant.now());
    }

    @Test
    void anInterruptedSendKeepsTheInterruptFlagAndSchedulesARetry() {
        LlmOutboxEventEntity interrupted = row("a");
        queue(interrupted);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        Thread.currentThread().interrupt();
        try {
            dispatcher.dispatch();

            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(interrupted.getAttempts()).isEqualTo(1);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void aRedeliveryCarriesTheSameEventIdAndKeyAsTheFirstAttempt() {
        LlmOutboxEventEntity event = row("attempt-1");
        queue(event);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(failed(new TimeoutException("broker down")))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch();
        ReflectionTestUtils.setField(event, "nextAttemptAt", Instant.EPOCH);
        dispatcher.dispatch();

        ArgumentCaptor<ProducerRecord<String, String>> sent = records();
        verify(kafkaTemplate, times(2)).send(sent.capture());
        assertThat(sent.getAllValues()).extracting(ProducerRecord::key).containsOnly("attempt-1");
        assertThat(sent.getAllValues()).extracting(record -> header(record, "eventId"))
                .containsOnly(event.getId().toString());
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.PUBLISHED);
    }

    @Test
    void aRowWhoseLockCannotBeTakenDoesNotStopTheRestOfTheBatch() {
        LlmOutboxEventEntity locked = row("a-locked");
        LlmOutboxEventEntity healthy = row("b-healthy");
        when(repository.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                eq(LlmOutboxStatus.PENDING), any(Instant.class))).thenReturn(List.of(locked, healthy));
        when(repository.findByIdForUpdate(locked.getId()))
                .thenThrow(new DataAccessResourceFailureException("connection lost"));
        when(repository.findByIdForUpdate(healthy.getId())).thenReturn(Optional.of(healthy));
        lenient().when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch();

        assertThat(healthy.getStatus()).isEqualTo(LlmOutboxStatus.PUBLISHED);
    }

    private void queue(LlmOutboxEventEntity... events) {
        when(repository.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                eq(LlmOutboxStatus.PENDING), any(Instant.class))).thenReturn(List.of(events));
        for (LlmOutboxEventEntity event : events) {
            when(repository.findByIdForUpdate(event.getId())).thenReturn(Optional.of(event));
        }
    }

    private static LlmOutboxEventEntity row(String aggregateId) {
        return LlmOutboxEventEntity.builder()
                .id(UUID.randomUUID())
                .aggregateId(aggregateId)
                .organizationId(UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b"))
                .eventType("ATTEMPT_CLOSED")
                .eventBody(BODY)
                .traceparent("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                .requestId("request-" + aggregateId)
                .status(LlmOutboxStatus.PENDING)
                .createdAt(Instant.parse("2026-09-27T12:00:00Z"))
                .nextAttemptAt(Instant.parse("2026-09-27T12:00:00Z"))
                .build();
    }

    private static CompletableFuture<SendResult<String, String>> failed(Throwable failure) {
        CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
        future.completeExceptionally(failure);
        return future;
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<ProducerRecord<String, String>> records() {
        return ArgumentCaptor.forClass((Class<ProducerRecord<String, String>>) (Class<?>) ProducerRecord.class);
    }

    private static String header(ProducerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }
}
