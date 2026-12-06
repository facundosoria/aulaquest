package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.configs.OutboxPublisherProperties;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the Outbox publisher service (US-02 T1b / T3).
 */
@ExtendWith(MockitoExtension.class)
class OutboxPublisherServiceImplTest {

    private static final String TOPIC = "administration.events";
    private static final String DLT_TOPIC = "administration.events.DLT";
    private static final String PARAM_KEY = "xp_base_dificultad";
    private static final String OTHER_PARAM_KEY = "reintentos_max";
    private static final String PAYLOAD = "{\"event_id\":\"a9b1c2d3-e4f5-4678-90ab-cdef12345678\","
            + "\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\",\"event_version\":1,"
            + "\"timestamp\":\"2026-09-19T14:30:00Z\",\"producer\":\"tema-12-backoffice-service\","
            + "\"payload\":{\"param_key\":\"xp_base_dificultad\",\"version\":2}}";
    private static final int BATCH_SIZE = 100;
    private static final long SEND_TIMEOUT_MS = 10000L;
    private static final int MAX_RETRIES = 5;
    private static final long BACKOFF_BASE_MS = 2000L;
    private static final long BACKOFF_MAX_MS = 120000L;
    private static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final String TRACEPARENT_HEADER = "traceparent";
    private static final String REQUEST_ID = "c7b2377a-6bdf-4ef8-a536-22442cf28d1c";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    @Mock
    private OutboxMessageRepository outboxMessageRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Captor
    private ArgumentCaptor<ProducerRecord<String, String>> recordCaptor;

    private OutboxPublisherProperties properties;

    private OutboxPublisherServiceImpl outboxPublisherService;

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @BeforeEach
    void setUp() {
        properties = new OutboxPublisherProperties();
        properties.setTopic(TOPIC);
        properties.setBatchSize(BATCH_SIZE);
        properties.setSendTimeoutMs(SEND_TIMEOUT_MS);
        properties.setMaxRetries(MAX_RETRIES);
        properties.setBackoffBaseMs(BACKOFF_BASE_MS);
        properties.setBackoffMaxMs(BACKOFF_MAX_MS);
        properties.setDltTopic(DLT_TOPIC);
        outboxPublisherService =
                new OutboxPublisherServiceImpl(outboxMessageRepository, kafkaTemplate, properties, Clock.systemUTC());
    }

    private OutboxMessage pendingMessage(String paramKey) {
        OutboxMessage message = new OutboxMessage();
        message.setId(UUID.randomUUID());
        message.setAggregateType("GlobalParameter");
        message.setAggregateId(paramKey);
        message.setParamKey(paramKey);
        message.setEventType("GLOBAL-CONFIGURATION-CHANGED");
        message.setPayload(PAYLOAD);
        message.setStatus(OutboxStatus.PENDING);
        message.setRetryCount(0);
        message.setCreatedAt(OffsetDateTime.now());
        return message;
    }

    private CompletableFuture<SendResult<String, String>> acknowledged() {
        return CompletableFuture.completedFuture(null);
    }

    private CompletableFuture<SendResult<String, String>> rejected() {
        return CompletableFuture.failedFuture(new IllegalStateException("broker unavailable"));
    }

    private ProducerRecord<String, String> recordFor(String topic, String key) {
        return argThat(producerRecord -> producerRecord != null
                && topic.equals(producerRecord.topic())
                && key.equals(producerRecord.key())
                && PAYLOAD.equals(producerRecord.value()));
    }

    private ProducerRecord<String, String> anyRecord() {
        return any();
    }

    private String headerValue(ProducerRecord<String, String> producerRecord, String headerName) {
        Header header = producerRecord.headers().lastHeader(headerName);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("No pending rows: Kafka is never contacted")
    void publishPendingMessages_noPendingRows_doesNotCallKafkaTemplate() {
        // GIVEN
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verifyNoInteractions(kafkaTemplate);
        verify(outboxMessageRepository, never()).save(any(OutboxMessage.class));
    }

    @Test
    @DisplayName("Pending rows are queried as PENDING with the configured batch size")
    void publishPendingMessages_always_queriesPendingRowsWithTheConfiguredBatchSize() {
        // GIVEN
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(outboxMessageRepository)
                .findReadyToPublish(eq(OutboxStatus.PENDING), any(OffsetDateTime.class), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(BATCH_SIZE);
        assertThat(pageableCaptor.getValue().getPageNumber()).isZero();
    }

    @Test
    @DisplayName("The parameter key is used as the Kafka partition key (CA4)")
    void publishPendingMessages_withPendingRow_publishesUsingParamKeyAsPartitionKey() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate).send(recordFor(TOPIC, PARAM_KEY));
    }

    @Test
    @DisplayName("An acknowledged row is marked PUBLISHED and its instant is stored")
    void publishPendingMessages_brokerAcknowledges_marksRowAsPublishedAndStoresTheInstant() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        ArgumentCaptor<OutboxMessage> savedCaptor = ArgumentCaptor.forClass(OutboxMessage.class);
        verify(outboxMessageRepository).save(savedCaptor.capture());
        assertThat(savedCaptor.getValue().getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(savedCaptor.getValue().getPublishedAt()).isNotNull();
    }

    @Test
    @DisplayName("A failing row within the retry budget is scheduled with exponential backoff")
    void publishPendingMessages_failureWithinBudget_schedulesBackoffRetry() {
        // GIVEN
        OutboxMessage failing = pendingMessage(PARAM_KEY);
        OutboxMessage succeeding = pendingMessage(OTHER_PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(failing, succeeding));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(rejected());
        when(kafkaTemplate.send(recordFor(TOPIC, OTHER_PARAM_KEY))).thenReturn(acknowledged());
        OffsetDateTime before = OffsetDateTime.now();

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        assertThat(failing.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(failing.getRetryCount()).isEqualTo(1);
        assertThat(failing.getNextAttemptAt()).isAfter(before);
        verify(outboxMessageRepository, times(1)).save(failing);
        assertThat(succeeding.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        verify(outboxMessageRepository, times(1)).save(succeeding);
    }

    @Test
    @DisplayName("After the retry budget the row is forwarded to the DLT and marked DEAD_LETTER")
    void publishPendingMessages_exhaustsRetries_forwardsToDltAndMarksDeadLetter() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        message.setRetryCount(MAX_RETRIES - 1);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(rejected());
        when(kafkaTemplate.send(recordFor(DLT_TOPIC, PARAM_KEY))).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate).send(recordFor(DLT_TOPIC, PARAM_KEY));
        ArgumentCaptor<OutboxMessage> savedCaptor = ArgumentCaptor.forClass(OutboxMessage.class);
        verify(outboxMessageRepository).save(savedCaptor.capture());
        assertThat(savedCaptor.getValue().getStatus()).isEqualTo(OutboxStatus.DEAD_LETTER);
        assertThat(savedCaptor.getValue().getPublishedAt()).isNotNull();
    }

    @Test
    @DisplayName("If the DLT is unavailable the row stays PENDING to be retried on the next cycle")
    void publishPendingMessages_dltUnavailable_keepsRowPending() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        message.setRetryCount(MAX_RETRIES - 1);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(rejected());
        when(kafkaTemplate.send(recordFor(DLT_TOPIC, PARAM_KEY))).thenReturn(rejected());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        assertThat(message.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(message.getNextAttemptAt()).isNotNull();
        verify(outboxMessageRepository, times(1)).save(message);
    }

    @Test
    @DisplayName("An interrupted send restores the interrupt flag and leaves the row PENDING")
    void publishPendingMessages_sendIsInterrupted_restoresTheInterruptFlagAndKeepsTheRowPending() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenAnswer(inv -> {
            Thread.currentThread().interrupt();
            return new CompletableFuture<>();
        });

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        assertThat(Thread.interrupted()).isTrue();
        assertThat(message.getStatus()).isEqualTo(OutboxStatus.PENDING);
        verify(outboxMessageRepository, never()).save(any(OutboxMessage.class));
    }

    @Test
    @DisplayName("A Kafka failure never escapes towards the scheduler")
    void publishPendingMessages_kafkaFails_doesNotPropagateTheExceptionToTheScheduler() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(anyRecord())).thenReturn(rejected());

        // WHEN + THEN
        assertThatCode(() -> outboxPublisherService.publishPendingMessages()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("A row with trace context carries X-Request-Id and traceparent as Kafka headers (T11)")
    void publishPendingMessages_rowWithTraceContext_addsRequestIdAndTraceparentHeaders() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        message.setRequestId(REQUEST_ID);
        message.setTraceparent(TRACEPARENT);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(anyRecord())).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertThat(headerValue(recordCaptor.getValue(), REQUEST_ID_HEADER)).isEqualTo(REQUEST_ID);
        assertThat(headerValue(recordCaptor.getValue(), TRACEPARENT_HEADER)).isEqualTo(TRACEPARENT);
    }

    @Test
    @DisplayName("A row that only knows its request id carries that single header")
    void publishPendingMessages_rowWithOnlyRequestId_addsOnlyTheRequestIdHeader() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        message.setRequestId(REQUEST_ID);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(anyRecord())).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertThat(headerValue(recordCaptor.getValue(), REQUEST_ID_HEADER)).isEqualTo(REQUEST_ID);
        assertThat(recordCaptor.getValue().headers().lastHeader(TRACEPARENT_HEADER)).isNull();
    }

    @Test
    @DisplayName("A row written outside an HTTP request is published without trace headers")
    void publishPendingMessages_rowWithoutTraceContext_addsNoHeaders() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(anyRecord())).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertThat(recordCaptor.getValue().headers()).isEmpty();
    }

    @Test
    @DisplayName("Blank trace values are never emitted as empty Kafka headers")
    void publishPendingMessages_rowWithBlankTraceContext_addsNoHeaders() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        message.setRequestId("   ");
        message.setTraceparent("");
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(anyRecord())).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertThat(recordCaptor.getValue().headers()).isEmpty();
    }

    @Test
    @DisplayName("A row forwarded to the DLT keeps its trace headers")
    void publishPendingMessages_exhaustsRetriesWithTraceContext_forwardsTheTraceHeadersToTheDlt() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        message.setRetryCount(MAX_RETRIES - 1);
        message.setRequestId(REQUEST_ID);
        message.setTraceparent(TRACEPARENT);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(rejected());
        when(kafkaTemplate.send(recordFor(DLT_TOPIC, PARAM_KEY))).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate, times(2)).send(recordCaptor.capture());
        ProducerRecord<String, String> dltRecord = recordCaptor.getAllValues().get(1);
        assertThat(dltRecord.topic()).isEqualTo(DLT_TOPIC);
        assertThat(headerValue(dltRecord, REQUEST_ID_HEADER)).isEqualTo(REQUEST_ID);
        assertThat(headerValue(dltRecord, TRACEPARENT_HEADER)).isEqualTo(TRACEPARENT);
    }

    @Test
    @DisplayName("Trace headers never alter the message key nor the serialized envelope")
    void publishPendingMessages_rowWithTraceContext_keepsTheKeyAndTheEnvelopeUntouched() {
        // GIVEN
        OutboxMessage message = pendingMessage(PARAM_KEY);
        message.setRequestId(REQUEST_ID);
        message.setTraceparent(TRACEPARENT);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(anyRecord())).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate).send(recordCaptor.capture());
        assertThat(recordCaptor.getValue().topic()).isEqualTo(TOPIC);
        assertThat(recordCaptor.getValue().key()).isEqualTo(PARAM_KEY);
        assertThat(recordCaptor.getValue().value()).isEqualTo(PAYLOAD);
    }

    @Test
    @DisplayName("A failed row blocks the newer rows of its key in the same cycle, not other keys")
    void publishPendingMessages_olderRowFails_skipsNewerRowsOfThatKeyOnly() {
        // GIVEN
        OutboxMessage olderOfKey = pendingMessage(PARAM_KEY);
        OutboxMessage newerOfKey = pendingMessage(PARAM_KEY);
        OutboxMessage otherKey = pendingMessage(OTHER_PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(olderOfKey, newerOfKey, otherKey));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(rejected());
        when(kafkaTemplate.send(recordFor(TOPIC, OTHER_PARAM_KEY))).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        verify(kafkaTemplate, times(1)).send(recordFor(TOPIC, PARAM_KEY));
        verify(outboxMessageRepository, never()).save(newerOfKey);
        assertThat(newerOfKey.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(newerOfKey.getRetryCount()).isZero();
        assertThat(otherKey.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
    }

    @Test
    @DisplayName("Rows of the same key are published in order when the older one is acknowledged")
    void publishPendingMessages_olderRowPublished_publishesNewerRowOfSameKeyInOrder() {
        // GIVEN
        OutboxMessage olderOfKey = pendingMessage(PARAM_KEY);
        OutboxMessage newerOfKey = pendingMessage(PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(olderOfKey, newerOfKey));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        InOrder inOrder = inOrder(outboxMessageRepository);
        inOrder.verify(outboxMessageRepository).save(olderOfKey);
        inOrder.verify(outboxMessageRepository).save(newerOfKey);
        assertThat(olderOfKey.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(newerOfKey.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
    }

    @Test
    @DisplayName("A row forwarded to the DLT does not block the newer rows of its key")
    void publishPendingMessages_olderRowDeadLettered_publishesNewerRowOfSameKey() {
        // GIVEN
        OutboxMessage olderOfKey = pendingMessage(PARAM_KEY);
        olderOfKey.setRetryCount(MAX_RETRIES - 1);
        OutboxMessage newerOfKey = pendingMessage(PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(olderOfKey, newerOfKey));
        when(kafkaTemplate.send(recordFor(DLT_TOPIC, PARAM_KEY))).thenReturn(acknowledged());
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(rejected(), acknowledged());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        assertThat(olderOfKey.getStatus()).isEqualTo(OutboxStatus.DEAD_LETTER);
        assertThat(newerOfKey.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
    }

    @Test
    @DisplayName("A row stuck because the DLT is unavailable keeps blocking the newer rows of its key")
    void publishPendingMessages_dltUnavailableForOlderRow_skipsNewerRowOfSameKey() {
        // GIVEN
        OutboxMessage olderOfKey = pendingMessage(PARAM_KEY);
        olderOfKey.setRetryCount(MAX_RETRIES - 1);
        OutboxMessage newerOfKey = pendingMessage(PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(olderOfKey, newerOfKey));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(rejected());
        when(kafkaTemplate.send(recordFor(DLT_TOPIC, PARAM_KEY))).thenReturn(rejected());

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        assertThat(olderOfKey.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(newerOfKey.getStatus()).isEqualTo(OutboxStatus.PENDING);
        verify(outboxMessageRepository, never()).save(newerOfKey);
    }

    @Test
    @DisplayName("An interrupted DLT send restores the interrupt flag and keeps the row PENDING")
    void publishPendingMessages_dltSendInterrupted_restoresTheInterruptFlagAndKeepsTheRowPending() {
        // GIVEN the row exhausted its retries and the DLT send never completes
        OutboxMessage message = pendingMessage(PARAM_KEY);
        message.setRetryCount(MAX_RETRIES - 1);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(rejected());
        when(kafkaTemplate.send(recordFor(DLT_TOPIC, PARAM_KEY))).thenAnswer(inv -> {
            Thread.currentThread().interrupt();
            return new CompletableFuture<>();
        });

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN the interrupt is restored and the row stays PENDING
        assertThat(Thread.interrupted()).isTrue();
        assertThat(message.getStatus()).isEqualTo(OutboxStatus.PENDING);
        verify(outboxMessageRepository, never()).save(any(OutboxMessage.class));
    }

    @Test
    @DisplayName("A slow batch stops starting rows once the next one could end after the lock expires")
    void publishPendingMessages_slowBatch_stopsBeforeTheLeaseCanExpire() {
        // GIVEN: the second row would start 251 s into a 300 s lease, whose last start is 250 s
        Instant start = Instant.parse("2026-10-31T12:00:00Z");
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(start, start, start.plusSeconds(251));
        OutboxPublisherServiceImpl slowPublisher =
                new OutboxPublisherServiceImpl(outboxMessageRepository, kafkaTemplate, properties, clock);
        OutboxMessage first = pendingMessage(PARAM_KEY);
        OutboxMessage second = pendingMessage(OTHER_PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(acknowledged());

        // WHEN
        slowPublisher.publishPendingMessages();

        // THEN: the second row is left PENDING for the next cycle, untouched
        assertThat(first.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(second.getStatus()).isEqualTo(OutboxStatus.PENDING);
        verify(kafkaTemplate, never()).send(recordFor(TOPIC, OTHER_PARAM_KEY));
        verify(outboxMessageRepository, never()).save(second);
    }

    @Test
    @DisplayName("A send() that can block before returning the future moves the last start of a row earlier")
    void publishPendingMessages_sendCanBlock_stopsStartingRowsEarlier() {
        // GIVEN: send() may wait 60 s for metadata, so a row takes up to 2 x (60 + 10) = 140 s and
        // the last start is 300 - 30 - 140 = 130 s into the lease; the second row would start at 131 s
        properties.setSendBlockMs(60_000L);
        Instant start = Instant.parse("2026-10-31T12:00:00Z");
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(start, start, start.plusSeconds(131));
        OutboxPublisherServiceImpl publisher =
                new OutboxPublisherServiceImpl(outboxMessageRepository, kafkaTemplate, properties, clock);
        OutboxMessage first = pendingMessage(PARAM_KEY);
        OutboxMessage second = pendingMessage(OTHER_PARAM_KEY);
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        when(kafkaTemplate.send(recordFor(TOPIC, PARAM_KEY))).thenReturn(acknowledged());

        // WHEN
        publisher.publishPendingMessages();

        // THEN: with the 10 s of the timeout alone it would have started (131 s < 250 s)
        assertThat(first.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(second.getStatus()).isEqualTo(OutboxStatus.PENDING);
        verify(kafkaTemplate, never()).send(recordFor(TOPIC, OTHER_PARAM_KEY));
    }

    @Test
    @DisplayName("A send block that leaves no room for one row in the lease stops the service from starting")
    void checkLeaseFitsOneRow_blockTooLong_throws() {
        // GIVEN: two sends of 60 s + 90 s plus the 30 s margin reach the 300 s lease
        properties.setSendBlockMs(60_000L);
        properties.setSendTimeoutMs(90_000L);

        // WHEN / THEN
        assertThatThrownBy(outboxPublisherService::checkLeaseFitsOneRow)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("send-timeout-ms=90000")
                .hasMessageContaining("send-block-ms=60000");
    }

    @Test
    @DisplayName("With the configured timeout, a row started at the last moment ends inside the lease, DLT included")
    void lease_configuredTimeout_coversTheWorstCaseOfTheLastRow() {
        // GIVEN
        Duration lease = Duration.parse(OutboxPublisherServiceImpl.LOCK_AT_MOST_FOR);
        Duration worstRow = Duration.ofMillis(SEND_TIMEOUT_MS).multipliedBy(2);
        Duration lastStart = lease.minus(OutboxPublisherServiceImpl.LEASE_MARGIN).minus(worstRow);

        // WHEN / THEN
        assertThat(lastStart.plus(worstRow)).isLessThan(lease);
        assertThatCode(outboxPublisherService::checkLeaseFitsOneRow).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("A send timeout that leaves no room for one row in the lease stops the service from starting")
    void checkLeaseFitsOneRow_timeoutTooLong_throws() {
        // GIVEN: two sends of 140 s plus the 30 s margin exceed the 300 s lease
        properties.setSendTimeoutMs(140_000L);

        // WHEN / THEN
        assertThatThrownBy(outboxPublisherService::checkLeaseFitsOneRow)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outbox.publisher.send-timeout-ms=140000");
    }

    @Test
    @DisplayName("An interrupted thread stops batch processing immediately without attempting remaining messages")
    void publishPendingMessages_interruptedThread_abortsBatchImmediately() {
        // GIVEN
        OutboxMessage message1 = pendingMessage("KEY-1");
        OutboxMessage message2 = pendingMessage("KEY-2");
        when(outboxMessageRepository.findReadyToPublish(
                        eq(OutboxStatus.PENDING), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(message1, message2));
        Thread.currentThread().interrupt();

        // WHEN
        outboxPublisherService.publishPendingMessages();

        // THEN
        assertThat(Thread.interrupted()).isTrue();
        verifyNoInteractions(kafkaTemplate);
    }
}
