package com.utn.socialnotifications.notifications.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import com.utn.socialnotifications.chat.moderation.repository.ModerationOutboxRepository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.DisconnectException;
import org.apache.kafka.common.errors.NetworkException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

/**
 * Unit test suite for {@link ModerationOutboxWorker} (HU 4/2 / T05).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU 4/2 / T05 - Moderation Outbox Worker Poller Tests")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class ModerationOutboxWorkerTest {

    private static final String TOPIC = "chat.events";

    @Mock
    private ModerationOutboxClaimer claimer;

    @Mock
    private ModerationOutboxRepository repository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private ModerationOutboxWorker worker;

    @BeforeEach
    void setUp() {
        worker = new ModerationOutboxWorker(
                claimer, repository, Optional.of(kafkaTemplate), TOPIC, 3);
    }

    @Test
    @DisplayName("Should publish pending outbox events to Kafka and mark them as PROCESSED")
    void shouldPublishPendingEventsSuccessfully() {
        UUID eventId = UUID.randomUUID();
        ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                .eventId(eventId)
                .aggregateType("ChatMessage")
                .aggregateId("msg-1")
                .eventType("MODERATION_DECISION_REVERSED")
                .payload("{\"test\":\"data\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createdAt(OffsetDateTime.now())
                .build();

        when(claimer.claimDue()).thenReturn(List.of(event));

        CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
        @SuppressWarnings("unchecked")
        SendResult<String, String> sendResult = mock(SendResult.class);
        future.complete(sendResult);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        when(kafkaTemplate.send(captor.capture())).thenReturn(future);

        worker.publishPendingEvents();

        assertEquals(OutboxStatus.PROCESSED, event.getStatus());
        assertNotNull(event.getProcessedAt());
        verify(repository).save(event);

        ProducerRecord<String, String> sentRecord = captor.getValue();
        assertEquals(TOPIC, sentRecord.topic());
        assertEquals("msg-1", sentRecord.key());
        assertEquals("{\"test\":\"data\"}", sentRecord.value());
        assertNotNull(sentRecord.headers().lastHeader("X-Request-Id"));
        assertNotNull(sentRecord.headers().lastHeader("traceparent"));
    }

    @Test
    @DisplayName("Should increment retry count on permanent failure and mark FAILED after max attempts")
    void shouldMarkFailedAfterMaxAttempts() {
        ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                .eventId(UUID.randomUUID())
                .aggregateType("ChatMessage")
                .aggregateId("msg-2")
                .eventType("MODERATION_DECISION_REVERSED")
                .payload("{\"test\":\"fail\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(2)
                .createdAt(OffsetDateTime.now())
                .build();

        when(claimer.claimDue()).thenReturn(List.of(event));

        CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
        future.completeExceptionally(new IllegalArgumentException("Bad payload"));

        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        worker.publishPendingEvents();

        assertEquals(OutboxStatus.FAILED, event.getStatus());
        assertEquals(3, event.getRetryCount());
        verify(repository).save(event);
    }

    @Test
    @DisplayName("Should not mark event FAILED on transient broker exception even if attempts reached max")
    void shouldNotExhaustRetryOnTransientBrokerException() {
        ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                .eventId(UUID.randomUUID())
                .aggregateType("ChatMessage")
                .aggregateId("msg-3")
                .eventType("MODERATION_DECISION_REVERSED")
                .payload("{\"test\":\"transient\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(2)
                .createdAt(OffsetDateTime.now())
                .build();

        when(claimer.claimDue()).thenReturn(List.of(event));

        CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
        future.completeExceptionally(new NetworkException("Connection refused"));

        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        worker.publishPendingEvents();

        assertEquals(OutboxStatus.PENDING, event.getStatus());
        assertEquals(3, event.getRetryCount());
        assertTrue(event.getNextAttemptAt().isAfter(Instant.now().minusSeconds(1)));
        verify(repository).save(event);
    }

    @Test
    @DisplayName("Should not mark event FAILED on Kafka TimeoutException wrapped in ExecutionException")
    void shouldNotExhaustRetryOnKafkaTimeoutExceptionWrappedInExecutionException() {
        ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                .eventId(UUID.randomUUID())
                .aggregateType("ChatMessage")
                .aggregateId("msg-4")
                .eventType("MODERATION_DECISION_REVERSED")
                .payload("{\"test\":\"kafka-timeout\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(2)
                .createdAt(OffsetDateTime.now())
                .build();

        when(claimer.claimDue()).thenReturn(List.of(event));

        CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
        future.completeExceptionally(new org.apache.kafka.common.errors.TimeoutException("Kafka timeout"));

        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        worker.publishPendingEvents();

        assertEquals(OutboxStatus.PENDING, event.getStatus());
        assertEquals(3, event.getRetryCount());
        assertTrue(event.getNextAttemptAt().isAfter(Instant.now().minusSeconds(1)));
        verify(repository).save(event);
    }

    @Test
    @DisplayName("Should not mark event FAILED on deeply nested transient Kafka DisconnectException")
    void shouldNotExhaustRetryOnDeeplyNestedKafkaTransientException() {
        ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                .eventId(UUID.randomUUID())
                .aggregateType("ChatMessage")
                .aggregateId("msg-5")
                .eventType("MODERATION_DECISION_REVERSED")
                .payload("{\"test\":\"disconnect\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(2)
                .createdAt(OffsetDateTime.now())
                .build();

        when(claimer.claimDue()).thenReturn(List.of(event));

        CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
        future.completeExceptionally(new RuntimeException("outer",
                new ExecutionException("middle", new DisconnectException("connection reset"))));

        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        worker.publishPendingEvents();

        assertEquals(OutboxStatus.PENDING, event.getStatus());
        assertEquals(3, event.getRetryCount());
        assertTrue(event.getNextAttemptAt().isAfter(Instant.now().minusSeconds(1)));
        verify(repository).save(event);
    }

    @Test
    @DisplayName("Should mark FAILED on permanent Kafka ApiException such as RecordTooLargeException")
    void shouldMarkFailedOnPermanentKafkaApiException() {
        ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                .eventId(UUID.randomUUID())
                .aggregateType("ChatMessage")
                .aggregateId("msg-6")
                .eventType("MODERATION_DECISION_REVERSED")
                .payload("{\"test\":\"too-large\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(2)
                .createdAt(OffsetDateTime.now())
                .build();

        when(claimer.claimDue()).thenReturn(List.of(event));

        CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
        future.completeExceptionally(new RecordTooLargeException("Record size 10MB exceeds limit"));

        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        worker.publishPendingEvents();

        assertEquals(OutboxStatus.FAILED, event.getStatus());
        assertEquals(3, event.getRetryCount());
        verify(repository).save(event);
    }

    @Test
    @DisplayName("Should do nothing when KafkaTemplate is not present")
    void shouldDoNothingWhenKafkaTemplateIsEmpty() {
        ModerationOutboxWorker localWorker = new ModerationOutboxWorker(
                claimer, repository, Optional.empty(), TOPIC, 3);

        localWorker.publishPendingEvents();

        verify(claimer, never()).claimDue();
    }
}
