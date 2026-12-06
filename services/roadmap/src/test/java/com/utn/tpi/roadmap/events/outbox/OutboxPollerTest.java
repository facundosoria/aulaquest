package com.utn.tpi.roadmap.events.outbox;

import com.utn.tpi.roadmap.support.TestOrganization;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas de la entrega en dos fases, el backoff, el lock y la DLT de {@link OutboxPoller}.
 */
@SpringBootTest
@SuppressWarnings("unchecked")
class OutboxPollerTest {

    private static final String TOPIC = "roadmap.events.topic";

    private static final String DLT = "roadmap.events.DLT";

    private static final OutboxProperties PROPERTIES = new OutboxProperties(
            3000L, 5, 50, Duration.ofSeconds(10),
            Duration.ofSeconds(3), Duration.ofMinutes(5), Duration.ofMinutes(10));

    private static final OutboxDeliveryProperties DELIVERY = new OutboxDeliveryProperties(
            Duration.ofSeconds(30), DLT, 50, "test-instance");

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private KafkaTemplate<Object, Object> kafkaTemplate;

    private SimpleMeterRegistry meterRegistry;

    private OutboxMetrics metrics;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
        kafkaTemplate = mock(KafkaTemplate.class);
        meterRegistry = new SimpleMeterRegistry();
        metrics = new OutboxMetrics(jdbc, meterRegistry);
    }

    @Test
    void whenTopicIsEmpty_sendIsNotCalledAndRowsRemainPending() {
        OutboxEventEntity event = createEvent(OutboxStatus.PENDING, 0);

        poller("").publishPending();

        verifyNoInteractions(kafkaTemplate);
        OutboxEventEntity reloaded = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertEquals(OutboxStatus.PENDING, reloaded.getStatus());
        assertEquals(0, reloaded.getAttempts());
        assertNull(reloaded.getLockedUntil());
    }

    @Test
    void whenSendSucceeds_eventIsMarkedPublishedWithTopicAndTimestamp() {
        OutboxEventEntity event = createEvent(OutboxStatus.PENDING, 0);
        stubSendSuccess(TOPIC);

        poller(TOPIC).publishPending();

        ArgumentCaptor<ProducerRecord<Object, Object>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertEquals(TOPIC, recordCaptor.getValue().topic());
        assertEquals(event.getMessageKey(), recordCaptor.getValue().key());
        assertEquals(event.getPayload(), recordCaptor.getValue().value());

        OutboxEventEntity reloaded = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, reloaded.getStatus());
        assertNotNull(reloaded.getPublishedAt());
        assertEquals(TOPIC, reloaded.getDestinationTopic());
        assertNull(reloaded.getLockedUntil());
        assertNull(reloaded.getLockedBy());
    }

    @Test
    void whenSendFails_attemptsIncrementedAndBackoffScheduledAndLockCleared() {
        OutboxEventEntity event = createEvent(OutboxStatus.PENDING, 0);
        stubSendFailure(TOPIC);

        poller(TOPIC).publishPending();

        OutboxEventEntity reloaded = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertEquals(OutboxStatus.PENDING, reloaded.getStatus());
        assertEquals(1, reloaded.getAttempts());
        assertNotNull(reloaded.getLastError());
        assertTrue(reloaded.getLastError().contains("Kafka broker connection timeout"));
        assertNotNull(reloaded.getNextAttemptAt());
        assertTrue(reloaded.getNextAttemptAt().isAfter(Instant.now()));
        assertNull(reloaded.getLockedUntil());
        assertNull(reloaded.getLockedBy());
        verify(kafkaTemplate, never()).send(argThat((ProducerRecord<Object, Object> record) ->
                DLT.equals(record.topic())));
    }

    @Test
    void whenFailsMaxAttemptsTimes_statusBecomesFailedAndNextRunDoesNotSend() {
        OutboxEventEntity event = createEvent(OutboxStatus.PENDING, 4);
        stubSendFailure(TOPIC);
        stubSendFailure(DLT);

        poller(TOPIC).publishPending();

        OutboxEventEntity reloaded = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertEquals(OutboxStatus.FAILED, reloaded.getStatus());
        assertEquals(5, reloaded.getAttempts());
        assertNotNull(reloaded.getLastError());
        assertNull(reloaded.getNextAttemptAt());
        assertNull(reloaded.getLockedUntil());

        clearInvocations(kafkaTemplate);
        poller(TOPIC).publishPending();
        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    void terminalFailurePublishesOriginalPayloadAndHeadersToDlt() {
        OutboxEventEntity event = createEvent(OutboxStatus.PENDING, 4);
        stubSendFailure(TOPIC);
        stubSendSuccess(DLT);

        poller(TOPIC).publishPending();

        ArgumentCaptor<ProducerRecord<Object, Object>> recordCaptor =
                ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, times(2)).send(recordCaptor.capture());
        ProducerRecord<Object, Object> deadLetter = recordCaptor.getValue();
        assertEquals(DLT, deadLetter.topic());
        assertEquals(event.getMessageKey(), deadLetter.key());
        assertEquals(event.getPayload(), deadLetter.value());
        assertEquals(event.getOrganizationId().toString(), header(deadLetter, "organization_id"));
        assertEquals(event.getTraceparent(), header(deadLetter, "traceparent"));
        assertEquals(event.getRequestId(), header(deadLetter, "X-Request-Id"));
        assertEquals(1.0d, meterRegistry.get(OutboxMetrics.DLT_PUBLISHED_COUNTER).counter().count());
        assertEquals(OutboxStatus.FAILED,
                outboxEventRepository.findById(event.getId()).orElseThrow().getStatus());
    }

    @Test
    void dltFailureKeepsFailedRowForManualRedrive() {
        OutboxEventEntity event = createEvent(OutboxStatus.PENDING, 4);
        stubSendFailure(TOPIC);
        stubSendFailure(DLT);

        poller(TOPIC).publishPending();

        OutboxEventEntity reloaded = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertEquals(OutboxStatus.FAILED, reloaded.getStatus());
        assertEquals(5, reloaded.getAttempts());
        assertEquals(1.0d, meterRegistry.get(OutboxMetrics.DLT_FAILED_COUNTER).counter().count());
        assertEquals(0.0d, meterRegistry.get(OutboxMetrics.DLT_PUBLISHED_COUNTER).counter().count());
    }

    @Test
    void expiredProcessingEventIsReclaimedAndPublished() {
        OutboxEventEntity event = createEvent(OutboxStatus.PROCESSING, 0);
        event.markProcessing(Instant.now().minusSeconds(5), "crashed-instance");
        outboxEventRepository.save(event);
        stubSendSuccess(TOPIC);

        poller(TOPIC).publishPending();

        OutboxEventEntity reloaded = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertEquals(OutboxStatus.PUBLISHED, reloaded.getStatus());
        assertEquals(TOPIC, reloaded.getDestinationTopic());
    }

    @Test
    void liveProcessingLockIsNotClaimedAgain() {
        OutboxEventEntity event = createEvent(OutboxStatus.PROCESSING, 0);
        event.markProcessing(Instant.now().plusSeconds(60), "live-instance");
        outboxEventRepository.save(event);

        poller(TOPIC).publishPending();

        verifyNoInteractions(kafkaTemplate);
        assertEquals(OutboxStatus.PROCESSING,
                outboxEventRepository.findById(event.getId()).orElseThrow().getStatus());
    }

    @Test
    void batchSizeAndCreatedAtOrderRespected() throws Exception {
        OutboxEventEntity e1 = createEvent(OutboxStatus.PENDING, 0);
        Thread.sleep(15);
        OutboxEventEntity e2 = createEvent(OutboxStatus.PENDING, 0);
        Thread.sleep(15);
        OutboxEventEntity e3 = createEvent(OutboxStatus.PENDING, 0);
        stubSendSuccess(TOPIC);

        OutboxProperties smallBatchProperties = new OutboxProperties(
                3000L, 5, 2, Duration.ofSeconds(10),
                Duration.ofSeconds(3), Duration.ofMinutes(5), Duration.ofMinutes(10));
        OutboxDeliveryProperties smallClaim = new OutboxDeliveryProperties(
                Duration.ofSeconds(30), DLT, 2, "test-instance");
        poller(TOPIC, smallBatchProperties, smallClaim).publishPending();

        assertEquals(OutboxStatus.PUBLISHED,
                outboxEventRepository.findById(e1.getId()).orElseThrow().getStatus());
        assertEquals(OutboxStatus.PUBLISHED,
                outboxEventRepository.findById(e2.getId()).orElseThrow().getStatus());
        assertEquals(OutboxStatus.PENDING,
                outboxEventRepository.findById(e3.getId()).orElseThrow().getStatus());
    }

    @Test
    void softDeletedRowsAreNotPublished() {
        OutboxEventEntity event = createEvent(OutboxStatus.PENDING, 0);
        event.softDelete();
        outboxEventRepository.save(event);
        stubSendSuccess(TOPIC);

        poller(TOPIC).publishPending();

        verifyNoInteractions(kafkaTemplate);
    }

    private OutboxPoller poller(String topic) {
        return poller(topic, PROPERTIES, DELIVERY);
    }

    private OutboxPoller poller(String topic, OutboxProperties properties, OutboxDeliveryProperties delivery) {
        OutboxClaimService claimService = new OutboxClaimService(
                outboxEventRepository, properties, delivery, transactionManager);
        return new OutboxPoller(kafkaTemplate, claimService, properties, delivery, metrics, topic,
                organizations());
    }

    private static OutboxOrganizations organizations() {
        OutboxOrganizations organizations = mock(OutboxOrganizations.class);
        when(organizations.pending()).thenReturn(java.util.List.of(TestOrganization.ID));
        return organizations;
    }

    private static String header(ProducerRecord<Object, Object> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private void stubSendSuccess(String destination) {
        when(kafkaTemplate.send(argThat((ProducerRecord<Object, Object> record) ->
                record != null && destination.equals(record.topic()))))
                .thenReturn((CompletableFuture) CompletableFuture.completedFuture(null));
    }

    private void stubSendFailure(String destination) {
        CompletableFuture<Object> failed = new CompletableFuture<>();
        failed.completeExceptionally(new KafkaException("Kafka broker connection timeout"));
        when(kafkaTemplate.send(argThat((ProducerRecord<Object, Object> record) ->
                record != null && destination.equals(record.topic())))).thenReturn((CompletableFuture) failed);
    }

    private OutboxEventEntity createEvent(OutboxStatus status, int attempts) {
        OutboxEventEntity entity = OutboxEventEntity.builder()
                .organizationId(TestOrganization.ID)
                .traceparent("00-12345678901234567890123456789012-1234567890123456-01")
                .requestId("request-test")
                .eventId(UUID.randomUUID())
                .eventType(OutboxService.NODE_COMPLETED)
                .aggregateType(OutboxService.AGGREGATE_NODE)
                .aggregateId(UUID.randomUUID())
                .courseCohortId(UUID.randomUUID())
                .messageKey(UUID.randomUUID().toString())
                .payload("{\"test\":\"payload\"}")
                .status(status)
                .attempts(attempts)
                .build();
        return outboxEventRepository.save(entity);
    }
}
