package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.configs.ObservabilityProperties;
import ar.edu.utn.frc.tup.p4.configs.ObservabilityQueryRunner;
import ar.edu.utn.frc.tup.p4.configs.OutboxFailureMetrics;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.OutboxRelayServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.errors.NetworkException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link OutboxRelayServiceImpl} (US-138 T07, design KD6;
 * transactional-outbox spec: "Relay delivery"; US-5219 T06: bounded retries
 * and failure state). A real {@link TransactionTemplate} over a mocked
 * {@link PlatformTransactionManager}, same FD4-style pattern as
 * {@code OrderConfirmationServiceImplTest}. The retry tests run on an
 * in-memory store that answers the repository query like the real one
 * (not processed, not failed, in order, limited) and on a mutable clock.
 */
@ExtendWith(MockitoExtension.class)
class OutboxRelayServiceTest {

    private static final String TOPIC = "accounting.events";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String MARKET_TOPIC = "market.events";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Instant START = Instant.parse("2026-10-01T12:00:00Z");
    private static final Duration BASE = Duration.ofMillis(MessagingProperties.DEFAULT_RELAY_BACKOFF_BASE_MS);
    private static final Duration BACKOFF_MAX = Duration.ofMillis(MessagingProperties.DEFAULT_RELAY_BACKOFF_MAX_MS);

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Mock
    private PlatformTransactionManager transactionManager;

    private MutableClock clock;

    private MessagingProperties properties;

    private OutboxRelayServiceImpl relayService;

    private SimpleMeterRegistry meterRegistry;

    private ListAppender<ILoggingEvent> relayLogs;

    /** Rows of the fake table, in delivery order. */
    private final List<OutboxEventEntity> store = new ArrayList<>();

    /** Student of each order, as the order lookup answers it. */
    private final Map<Long, String> studentByOrderId = new HashMap<>();

    /** What the fake broker received, in order. */
    private final List<Sent> sent = new ArrayList<>();

    /** Event types whose send completes with an error. */
    private final Set<String> failingEventTypes = new HashSet<>();

    /** Event types whose send throws at once, as with the broker down. */
    private final Set<String> throwingEventTypes = new HashSet<>();

    /** Event types whose acknowledgment wait times out. */
    private final Set<String> timingOutEventTypes = new HashSet<>();

    /** Event types whose acknowledgment wait is interrupted. */
    private final Set<String> interruptedEventTypes = new HashSet<>();

    /** Event types whose send completes with a transient Kafka error (a retry may succeed). */
    private final Set<String> transientEventTypes = new HashSet<>();

    /** Event types whose send completes with a permanent Kafka error (a retry cannot succeed). */
    private final Set<String> permanentEventTypes = new HashSet<>();

    /** Event types whose send throws a Kafka interrupt exception at once. */
    private final Set<String> kafkaInterruptDirectEventTypes = new HashSet<>();

    /** Event types whose send completes with a Kafka interrupt exception, wrapped by the future. */
    private final Set<String> kafkaInterruptWrappedEventTypes = new HashSet<>();

    /** Event types whose send throws the producer-closed error at once (producer closed by a shutdown). */
    private final Set<String> producerClosedDirectEventTypes = new HashSet<>();

    /** Event types whose send completes with the closed-while-sending error, wrapped by the future. */
    private final Set<String> producerClosedWrappedEventTypes = new HashSet<>();

    /** Runs when a message reaches the fake broker, before it answers. */
    private java.util.function.Consumer<Sent> onSend = message -> { };

    private boolean brokerDown;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        clock = new MutableClock(START);
        properties = new MessagingProperties();
        ObservabilityProperties observability = new ObservabilityProperties();
        meterRegistry = new SimpleMeterRegistry();
        OutboxFailureMetrics failureMetrics = new OutboxFailureMetrics(outboxEventRepository, meterRegistry,
                observability, clock, new ObservabilityQueryRunner(transactionManager, observability));
        failureMetrics.registerMetrics();
        relayService = new OutboxRelayServiceImpl(outboxEventRepository, orderRepository, kafkaTemplate,
                transactionTemplate, properties, clock, failureMetrics);
        Logger relayLogger = (Logger) LoggerFactory.getLogger(OutboxRelayServiceImpl.class);
        relayLogger.setLevel(Level.DEBUG);
        relayLogs = new ListAppender<>();
        relayLogs.start();
        relayLogger.addAppender(relayLogs);
    }

    @AfterEach
    void clearInterruptFlag() {
        Thread.interrupted();
        ((Logger) LoggerFactory.getLogger(OutboxRelayServiceImpl.class)).detachAppender(relayLogs);
    }

    /** One message the fake broker received. */
    private record Sent(String topic, String key, String payload, String organizationHeader) {
        boolean is(String eventType) {
            return payload.contains(eventType);
        }
    }

    private static ProducerRecord<String, String> anyRecord() {
        return ArgumentMatchers.<ProducerRecord<String, String>>any();
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<ProducerRecord<String, String>> recordCaptor() {
        return ArgumentCaptor.forClass((Class<ProducerRecord<String, String>>) (Class<?>) ProducerRecord.class);
    }

    /** Matches the record of a message with this topic, key and payload, whatever its headers. */
    private static ProducerRecord<String, String> record(String topic, String key, String payload) {
        return argThat(r -> r != null && topic.equals(r.topic()) && java.util.Objects.equals(key, r.key())
                && payload.equals(r.value()));
    }

    /** A clock the test moves by hand. */
    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private OutboxEventEntity row(long orderAggregateId, String eventType) {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(java.util.UUID.randomUUID())
                .aggregateType("ORDER")
                .aggregateId(orderAggregateId)
                .topic(TOPIC)
                .eventType(eventType)
                .payload("{\"eventType\":\"" + eventType + "\"}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
    }

    private OutboxEventEntity offerRow(long offerId, String courseId) {
        return offerRow(offerId, courseId, "CATALOG_OFFER_PUBLISHED");
    }

    private OutboxEventEntity offerRow(long offerId, String courseId, String eventType) {
        java.util.UUID eventId = java.util.UUID.randomUUID();
        return OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(eventId)
                .aggregateType(OutboxEventEntity.AGGREGATE_OFFER)
                .aggregateId(offerId)
                .messageKey(courseId)
                .topic(MARKET_TOPIC)
                .eventType(eventType)
                .payload("{\"eventId\":\"" + eventId + "\",\"eventType\":\"" + eventType + "\"}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
    }

    private OutboxEventEntity contributionRow(long contributionId, String studentId, String eventType) {
        UUID eventId = UUID.randomUUID();
        return OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(eventId)
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION)
                .aggregateId(contributionId)
                .messageKey(studentId)
                .topic(TOPIC)
                .eventType(eventType)
                .payload("{\"eventId\":\"" + eventId + "\",\"eventType\":\"" + eventType + "\"}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
    }

    private OutboxEventEntity bidRow(long bidId, String studentId, String eventType) {
        UUID eventId = UUID.randomUUID();
        return OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(eventId)
                .aggregateType(OutboxEventEntity.AGGREGATE_AUCTION_BID)
                .aggregateId(bidId)
                .messageKey(SagaRouting.accountKey(studentId, COURSE_ID))
                .topic(TOPIC)
                .eventType(eventType)
                .payload("{\"eventId\":\"" + eventId + "\",\"eventType\":\"" + eventType + "\"}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
    }

    private OrderEntity orderWithStudent(Long id, String studentId) {
        LocalDateTime now = LocalDateTime.now();
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .courseId("COURSE_PROG4_2026")
                .studentId(studentId)
                .offerId(7L)
                .appliedPrice(java.math.BigDecimal.TEN)
                .status(OrderStatus.HOLD_REQUESTED)
                .idempotencyKey("idemp-relay-" + id)
                .createdAt(now)
                .updatedAt(now)
                .deleted(false)
                .build();
    }

    @SuppressWarnings("unchecked")
    private CompletableFuture<SendResult<String, String>> successFuture() {
        return CompletableFuture.completedFuture(mock(SendResult.class));
    }

    @SuppressWarnings("unchecked")
    private CompletableFuture<SendResult<String, String>> futureWhoseWaitThrows(Exception exception) {
        try {
            CompletableFuture<SendResult<String, String>> future = mock(CompletableFuture.class);
            when(future.get(anyLong(), any(TimeUnit.class))).thenThrow(exception);
            return future;
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private CompletableFuture<SendResult<String, String>> failedFuture() {
        return failedFuture(new RuntimeException("broker unreachable"));
    }

    private CompletableFuture<SendResult<String, String>> failedFuture(Throwable error) {
        CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(error);
        return failed;
    }

    /**
     * Loads the fake table and wires the repositories and the broker to it:
     * the query answers like the real one, {@code findById} reads the table,
     * the order lookup answers {@link #studentByOrderId} and the broker
     * records every send.
     */
    private void givenStore(OutboxEventEntity... rows) {
        store.addAll(List.of(rows));
        lenient().when(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(
                any(Limit.class))).thenAnswer(invocation -> {
                    Limit limit = invocation.getArgument(0);
                    return store.stream()
                            .filter(r -> !r.isProcessed() && !r.isFailed())
                            .limit(limit.max())
                            .toList();
                });
        lenient().when(outboxEventRepository.findPendingAfter(any(), any(UUID.class), any(Limit.class)))
                .thenAnswer(invocation -> {
                    UUID afterId = invocation.getArgument(1);
                    Limit limit = invocation.getArgument(2);
                    int from = 1 + store.indexOf(store.stream()
                            .filter(r -> r.getId().equals(afterId)).findFirst().orElseThrow());
                    return store.subList(from, store.size()).stream()
                            .filter(r -> !r.isProcessed() && !r.isFailed())
                            .limit(limit.max())
                            .toList();
                });
        lenient().when(outboxEventRepository.countByProcessedFalseAndFailedFalse())
                .thenAnswer(invocation -> store.stream().filter(r -> !r.isProcessed() && !r.isFailed()).count());
        lenient().when(outboxEventRepository.findById(any(UUID.class))).thenAnswer(invocation ->
                store.stream().filter(r -> r.getId().equals(invocation.getArgument(0))).findFirst());
        lenient().when(orderRepository.findAllById(any())).thenAnswer(invocation -> {
            List<OrderEntity> orders = new ArrayList<>();
            for (Long id : invocation.<Iterable<Long>>getArgument(0)) {
                if (studentByOrderId.containsKey(id)) {
                    orders.add(orderWithStudent(id, studentByOrderId.get(id)));
                }
            }
            return orders;
        });
        lenient().when(kafkaTemplate.send(anyRecord())).thenAnswer(invocation -> {
            ProducerRecord<String, String> record = invocation.getArgument(0);
            org.apache.kafka.common.header.Header header = record.headers().lastHeader("organization_id");
            Sent message = new Sent(record.topic(), record.key(), record.value(),
                    header == null ? null : new String(header.value(), java.nio.charset.StandardCharsets.UTF_8));
            sent.add(message);
            onSend.accept(message);
            if (brokerDown || throwingEventTypes.stream().anyMatch(message::is)) {
                throw new IllegalStateException("Kafka is down");
            }
            if (producerClosedDirectEventTypes.stream().anyMatch(message::is)) {
                throw new IllegalStateException("Cannot perform operation after producer has been closed");
            }
            if (producerClosedWrappedEventTypes.stream().anyMatch(message::is)) {
                return failedFuture(new org.apache.kafka.common.KafkaException(
                        "Producer closed while send in progress"));
            }
            if (kafkaInterruptDirectEventTypes.stream().anyMatch(message::is)) {
                throw new InterruptException("interrupted in send");
            }
            if (kafkaInterruptWrappedEventTypes.stream().anyMatch(message::is)) {
                return failedFuture(new InterruptException("interrupted while waiting"));
            }
            if (transientEventTypes.stream().anyMatch(message::is)) {
                return failedFuture(new NetworkException("broker unreachable"));
            }
            if (permanentEventTypes.stream().anyMatch(message::is)) {
                return failedFuture(new RecordTooLargeException("record too large"));
            }
            if (timingOutEventTypes.stream().anyMatch(message::is)) {
                return futureWhoseWaitThrows(new TimeoutException("no ack"));
            }
            if (interruptedEventTypes.stream().anyMatch(message::is)) {
                return futureWhoseWaitThrows(new InterruptedException("stop"));
            }
            if (failingEventTypes.stream().anyMatch(message::is)) {
                return failedFuture();
            }
            return successFuture();
        });
    }

    /**
     * Compares two rows the way Postgres orders them for the relay: by
     * {@code created_at}, then by {@code uuid} as unsigned bytes, which is NOT
     * {@link UUID#compareTo} (signed).
     */
    private long sentCount(String eventType) {
        return sent.stream().filter(s -> s.is(eventType)).count();
    }

    private List<String> sentKeys() {
        return sent.stream().map(Sent::key).toList();
    }

    /** Moves the clock to the retry time of the row. */
    private void advanceToRetryTimeOf(OutboxEventEntity row) {
        clock.set(row.getNextAttemptAt());
    }

    @Test
    @DisplayName("relayPendingEvents: no unprocessed rows sends nothing")
    void relayPendingEvents_shouldSendNothing_whenNoUnprocessedRows() {
        when(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(any(Limit.class)))
                .thenReturn(List.of());

        relayService.relayPendingEvents();

        verify(kafkaTemplate, never()).send(anyRecord());
    }

    @Test
    @DisplayName("relayPendingEvents: every row travels with its own organization in the organization_id header")
    void relayPendingEvents_shouldSendTheOrganizationOfEachRowInTheHeader() {
        OutboxEventEntity ofA = row(1L, "EVT_A");
        OutboxEventEntity ofB = row(2L, "EVT_B");
        ofA.setOrganizationId(TestOrganizations.ORG_A);
        ofB.setOrganizationId(TestOrganizations.ORG_B);
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        givenStore(ofA, ofB);

        relayService.relayPendingEvents();

        assertThat(sent).extracting(Sent::organizationHeader)
                .containsExactly(TestOrganizations.ORG_A.toString(), TestOrganizations.ORG_B.toString());
        assertThat(sent).extracting(Sent::payload).containsExactly(ofA.getPayload(), ofB.getPayload());
        assertThat(OutboxRelayServiceImpl.ORGANIZATION_ID_HEADER).isEqualTo("organization_id");
    }

    @Test
    @DisplayName("relayPendingEvents: asks the repository for a batch of the configured size")
    void relayPendingEvents_shouldQueryWithConfiguredBatchSize() {
        properties.getRelay().setBatchSize(7);
        when(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(any(Limit.class)))
                .thenReturn(List.of());

        relayService.relayPendingEvents();

        ArgumentCaptor<Limit> limitCaptor = ArgumentCaptor.forClass(Limit.class);
        verify(outboxEventRepository).findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(
                limitCaptor.capture());
        assertThat(limitCaptor.getValue().max()).isEqualTo(7);
    }

    @Test
    @DisplayName("relayPendingEvents: sends each row keyed by studentId and marks it processed after ack")
    void relayPendingEvents_shouldSendSequentially_keyedByStudentId_andMarkProcessed() {
        OutboxEventEntity row1 = row(1L, "HOLD_CREATE_REQUESTED");
        OutboxEventEntity row2 = row(2L, "HOLD_CREATE_REQUESTED");
        when(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(any(Limit.class)))
                .thenReturn(List.of(row1, row2));
        when(orderRepository.findAllById(any())).thenReturn(
                List.of(orderWithStudent(1L, STUDENT_ID), orderWithStudent(2L, "usr-student-002")));
        when(kafkaTemplate.send(anyRecord())).thenReturn(successFuture());
        when(outboxEventRepository.findById(row1.getId())).thenReturn(java.util.Optional.of(row1));
        when(outboxEventRepository.findById(row2.getId())).thenReturn(java.util.Optional.of(row2));

        relayService.relayPendingEvents();

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor = recordCaptor();
        verify(kafkaTemplate, times(2)).send(recordCaptor.capture());
        assertThat(recordCaptor.getAllValues()).extracting(ProducerRecord::topic).containsOnly(TOPIC);
        assertThat(recordCaptor.getAllValues()).extracting(ProducerRecord::key)
                .containsExactly(STUDENT_ID, "usr-student-002");
        assertThat(row1.isProcessed()).isTrue();
        assertThat(row2.isProcessed()).isTrue();
        assertThat(row1.getAttempts()).isZero();
        assertThat(row1.isFailed()).isFalse();
    }

    @Test
    @DisplayName("US-5219 T06: a failed send counts one attempt, leaves the row pending and schedules the next try")
    void relayPendingEvents_shouldCountOneAttemptAndScheduleRetry_whenSendFails() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        givenStore(first);

        relayService.relayPendingEvents();

        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(first.isProcessed()).isFalse();
        assertThat(first.isFailed()).isFalse();
        assertThat(first.getNextAttemptAt()).isEqualTo(START.plus(BASE));
    }

    @Test
    @DisplayName("US-5219 T06: the wait doubles with every failure and stops growing at backoffMaxMs")
    void relayPendingEvents_shouldGrowBackoffAndCapIt_whenSendKeepsFailing() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        properties.getRelay().setMaxAttempts(100);
        givenStore(first);

        List<Long> waitsMs = new ArrayList<>();
        for (int tick = 0; tick < 12; tick++) {
            relayService.relayPendingEvents();
            waitsMs.add(Duration.between(clock.instant(), first.getNextAttemptAt()).toMillis());
            advanceToRetryTimeOf(first);
        }

        assertThat(waitsMs).containsExactly(2000L, 4000L, 8000L, 16000L, 32000L, 64000L, 128000L, 256000L,
                300000L, 300000L, 300000L, 300000L);
        assertThat(first.getAttempts()).isEqualTo(12);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 20, 31, 32, 33, 40, 41, 62, 63, 64, 65, 1000, 1_000_000})
    @DisplayName("US-5219 T06: the wait is base * 2^(attempts-1) capped at the maximum, without overflow")
    void relayPendingEvents_shouldComputeBackoffWithoutOverflow_forAnyAttemptCount(int attemptsAfterFailure) {
        long base = 3L;
        long max = 1_000_000_000_000L;
        properties.getRelay().setBackoffBaseMs(base);
        properties.getRelay().setBackoffMaxMs(max);
        properties.getRelay().setMaxAttempts(Integer.MAX_VALUE);
        OutboxEventEntity first = row(1L, "EVT_A1");
        first.setAttempts(attemptsAfterFailure - 1);
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        givenStore(first);

        relayService.relayPendingEvents();

        BigInteger uncapped = BigInteger.valueOf(base).shiftLeft(attemptsAfterFailure - 1);
        long expected = uncapped.min(BigInteger.valueOf(max)).longValueExact();
        assertThat(first.getAttempts()).isEqualTo(attemptsAfterFailure);
        assertThat(Duration.between(START, first.getNextAttemptAt()).toMillis()).isEqualTo(expected);
    }

    @Test
    @DisplayName("US-5219 T06: a huge base is capped at the maximum instead of overflowing")
    void relayPendingEvents_shouldCapAtMax_whenBaseIsHuge() {
        properties.getRelay().setBackoffBaseMs(Long.MAX_VALUE / 2);
        properties.getRelay().setMaxAttempts(100);
        OutboxEventEntity first = row(1L, "EVT_A1");
        first.setAttempts(5);
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        givenStore(first);

        relayService.relayPendingEvents();

        assertThat(first.getNextAttemptAt()).isEqualTo(START.plus(BACKOFF_MAX));
    }

    @Test
    @DisplayName("US-5219 T06: a maximum below the base wins over the base")
    void relayPendingEvents_shouldUseMax_whenMaxIsBelowBase() {
        properties.getRelay().setBackoffBaseMs(5000L);
        properties.getRelay().setBackoffMaxMs(1000L);
        OutboxEventEntity first = row(1L, "EVT_A1");
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        givenStore(first);

        relayService.relayPendingEvents();

        assertThat(first.getNextAttemptAt()).isEqualTo(START.plusMillis(1000L));
    }

    @Test
    @DisplayName("US-5219 T06: a failure does not stop the tick: rows of other keys are still sent")
    void relayPendingEvents_shouldSendRowsOfOtherKeys_whenOneRowFails() {
        OutboxEventEntity failing = row(1L, "EVT_A1");
        OutboxEventEntity otherStudent = row(2L, "EVT_B1");
        OutboxEventEntity offer = offerRow(7L, COURSE_ID, "EVT_OFFER");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        failingEventTypes.add("EVT_A1");
        givenStore(failing, otherStudent, offer);

        relayService.relayPendingEvents();

        assertThat(failing.isProcessed()).isFalse();
        assertThat(otherStudent.isProcessed()).isTrue();
        assertThat(offer.isProcessed()).isTrue();
        assertThat(sentKeys()).containsExactly(STUDENT_ID, "usr-student-002", COURSE_ID);
    }

    @Test
    @DisplayName("US-5219 T06: after a failure the later rows of the same key are skipped in that tick and the "
            + "next ticks while the failed row waits; order per key is kept")
    void relayPendingEvents_shouldSkipSameKeyRows_whileFailedRowWaits() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        OutboxEventEntity second = row(1L, "EVT_A2");
        OutboxEventEntity otherKey = row(2L, "EVT_B1");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        failingEventTypes.add("EVT_A1");
        givenStore(first, second, otherKey);

        relayService.relayPendingEvents();

        assertThat(sentCount("EVT_A1")).isEqualTo(1);
        assertThat(sentCount("EVT_A2")).isZero();
        assertThat(second.getAttempts()).isZero();
        assertThat(otherKey.isProcessed()).isTrue();

        clock.advance(BASE.minusMillis(1));
        relayService.relayPendingEvents();

        assertThat(sentCount("EVT_A1")).as("the failed row still waits").isEqualTo(1);
        assertThat(sentCount("EVT_A2")).as("its successor must not overtake it").isZero();
        assertThat(second.getAttempts()).isZero();

        failingEventTypes.clear();
        clock.advance(Duration.ofMillis(1));
        relayService.relayPendingEvents();

        assertThat(sent).as("A1 failed once, then A1 and A2 in order").hasSize(4);
        assertThat(sent.get(sent.size() - 2).is("EVT_A1")).isTrue();
        assertThat(sent.get(sent.size() - 1).is("EVT_A2")).isTrue();
        assertThat(first.isProcessed()).isTrue();
        assertThat(second.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-5219 T06: at the maximum of attempts the row is failed, its key is released and it is never "
            + "selected again")
    void relayPendingEvents_shouldFailRowAndReleaseItsKey_whenMaxAttemptsReached() {
        properties.getRelay().setMaxAttempts(2);
        OutboxEventEntity first = row(1L, "EVT_A1");
        OutboxEventEntity second = row(1L, "EVT_A2");
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        givenStore(first, second);

        relayService.relayPendingEvents();
        assertThat(first.isFailed()).isFalse();
        assertThat(sentCount("EVT_A2")).isZero();

        advanceToRetryTimeOf(first);
        relayService.relayPendingEvents();

        assertThat(first.getAttempts()).isEqualTo(2);
        assertThat(first.isFailed()).isTrue();
        assertThat(first.isProcessed()).isFalse();
        assertThat(first.getNextAttemptAt()).isNull();
        assertThat(second.isProcessed()).as("the key is released in the very tick of the last failure").isTrue();

        clock.advance(BACKOFF_MAX);
        relayService.relayPendingEvents();

        assertThat(sentCount("EVT_A1")).as("a failed row is not queried again").isEqualTo(2);
        assertThat(sentCount("EVT_A2")).isEqualTo(1);
        assertThat(first.getAttempts()).isEqualTo(2);
    }

    @Test
    @DisplayName("US-5219 T06: with maxAttempts = 1 the first failure already leaves the row failed")
    void relayPendingEvents_shouldFailRowAtFirstFailure_whenMaxAttemptsIsOne() {
        properties.getRelay().setMaxAttempts(1);
        OutboxEventEntity first = row(1L, "EVT_A1");
        OutboxEventEntity second = row(1L, "EVT_A2");
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        givenStore(first, second);

        relayService.relayPendingEvents();

        assertThat(first.isFailed()).isTrue();
        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(second.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-5219 T06: a row whose retry time is in the future is not sent; one whose time came is sent")
    void relayPendingEvents_shouldSendOnlyRowsWhoseRetryTimeCame() {
        OutboxEventEntity waiting = row(1L, "EVT_A1");
        waiting.setAttempts(3);
        waiting.setNextAttemptAt(START.plusSeconds(1));
        OutboxEventEntity due = row(2L, "EVT_B1");
        due.setAttempts(3);
        due.setNextAttemptAt(START);
        OutboxEventEntity overdue = row(3L, "EVT_C1");
        overdue.setNextAttemptAt(START.minusSeconds(60));
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        studentByOrderId.put(3L, "usr-student-003");
        givenStore(waiting, due, overdue);

        relayService.relayPendingEvents();

        assertThat(sentCount("EVT_A1")).isZero();
        assertThat(waiting.isProcessed()).isFalse();
        assertThat(waiting.getAttempts()).as("a waiting row is not an attempt").isEqualTo(3);
        assertThat(due.isProcessed()).isTrue();
        assertThat(overdue.isProcessed()).isTrue();

        clock.advance(Duration.ofSeconds(1));
        relayService.relayPendingEvents();

        assertThat(waiting.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-5219 T06: a waiting row holds back the later rows of its key but not the others")
    void relayPendingEvents_shouldBlockKeyOfWaitingRow_only() {
        OutboxEventEntity waiting = row(1L, "EVT_A1");
        waiting.setAttempts(1);
        waiting.setNextAttemptAt(START.plusSeconds(30));
        OutboxEventEntity behind = row(1L, "EVT_A2");
        OutboxEventEntity otherKey = row(2L, "EVT_B1");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        givenStore(waiting, behind, otherKey);

        relayService.relayPendingEvents();

        assertThat(behind.isProcessed()).isFalse();
        assertThat(behind.getAttempts()).isZero();
        assertThat(otherKey.isProcessed()).isTrue();
        assertThat(sent).hasSize(1);
    }

    @Test
    @DisplayName("relayPendingEvents: rows waiting out their backoff do not fill the batch and starve a newer row")
    void relayPendingEvents_shouldPagePastWaitingRows_whenTheyFillTheBatch() {
        properties.getRelay().setBatchSize(2);
        OutboxEventEntity waitingA = row(1L, "EVT_A1");
        waitingA.setAttempts(3);
        waitingA.setNextAttemptAt(START.plusSeconds(120));
        OutboxEventEntity waitingB = row(2L, "EVT_B1");
        waitingB.setAttempts(3);
        waitingB.setNextAttemptAt(START.plusSeconds(120));
        OutboxEventEntity fresh = row(3L, "EVT_C1");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        studentByOrderId.put(3L, "usr-student-003");
        givenStore(waitingA, waitingB, fresh);

        relayService.relayPendingEvents();

        assertThat(fresh.isProcessed()).isTrue();
        assertThat(waitingA.isProcessed()).isFalse();
        assertThat(waitingB.isProcessed()).isFalse();
        assertThat(sent).hasSize(1);
    }

    @Test
    @DisplayName("relayPendingEvents: a row waiting out its backoff still holds back its key on the next page")
    void relayPendingEvents_shouldKeepKeyBlockedAcrossPages() {
        properties.getRelay().setBatchSize(1);
        OutboxEventEntity waiting = row(1L, "EVT_A1");
        waiting.setAttempts(1);
        waiting.setNextAttemptAt(START.plusSeconds(30));
        OutboxEventEntity behind = row(1L, "EVT_A2");
        studentByOrderId.put(1L, STUDENT_ID);
        givenStore(waiting, behind);

        relayService.relayPendingEvents();

        assertThat(behind.isProcessed()).isFalse();
        assertThat(sent).isEmpty();
    }

    @Test
    @DisplayName("US-5219 T06 scenario: three pending notices, the first one always rejected: after more ticks "
            + "than maxAttempts the first is failed and the other two are sent")
    void relayPendingEvents_shouldFailFirstAndSendTheRest_whenFirstIsAlwaysRejected() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        OutboxEventEntity second = row(2L, "EVT_B1");
        OutboxEventEntity third = row(3L, "EVT_C1");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        studentByOrderId.put(3L, "usr-student-003");
        failingEventTypes.add("EVT_A1");
        givenStore(first, second, third);
        int maxAttempts = properties.getRelay().getMaxAttempts();

        for (int tick = 0; tick < maxAttempts + 3; tick++) {
            relayService.relayPendingEvents();
            clock.advance(BACKOFF_MAX);
        }

        assertThat(first.isFailed()).isTrue();
        assertThat(first.isProcessed()).isFalse();
        assertThat(first.getAttempts()).isEqualTo(maxAttempts);
        assertThat(second.isProcessed()).isTrue();
        assertThat(third.isProcessed()).isTrue();
        assertThat(sentCount("EVT_A1")).isEqualTo(maxAttempts);
        assertThat(sentCount("EVT_B1")).isEqualTo(1);
        assertThat(sentCount("EVT_C1")).isEqualTo(1);
    }

    @Test
    @DisplayName("US-5219 T06: Kafka down (send throws at once): no exception escapes, every row counts an attempt "
            + "and ends failed")
    void relayPendingEvents_shouldHandleSynchronousSendException_likeAnyFailure() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        OutboxEventEntity second = row(2L, "EVT_B1");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        brokerDown = true;
        givenStore(first, second);

        assertThatCode(() -> relayService.relayPendingEvents()).doesNotThrowAnyException();

        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(second.getAttempts()).isEqualTo(1);
        assertThat(first.getNextAttemptAt()).isEqualTo(START.plus(BASE));
        assertThat(second.getNextAttemptAt()).isEqualTo(START.plus(BASE));

        for (int tick = 0; tick < properties.getRelay().getMaxAttempts(); tick++) {
            clock.advance(BACKOFF_MAX);
            assertThatCode(() -> relayService.relayPendingEvents()).doesNotThrowAnyException();
        }

        assertThat(first.isFailed()).isTrue();
        assertThat(second.isFailed()).isTrue();
        assertThat(first.isProcessed()).isFalse();
        assertThat(second.isProcessed()).isFalse();
    }

    @Test
    @DisplayName("US-5219 T06: a synchronous exception is handled like a failed future: later rows of other keys go on")
    void relayPendingEvents_shouldGoOn_afterSynchronousSendException() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        OutboxEventEntity second = row(2L, "EVT_B1");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        throwingEventTypes.add("EVT_A1");
        givenStore(first, second);

        assertThatCode(() -> relayService.relayPendingEvents()).doesNotThrowAnyException();

        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(second.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-5219 T06: an acknowledgment timeout counts as a failed attempt and the tick goes on")
    void relayPendingEvents_shouldCountTimeoutAsFailure_andGoOn() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        OutboxEventEntity second = row(2L, "EVT_B1");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        timingOutEventTypes.add("EVT_A1");
        givenStore(first, second);

        assertThatCode(() -> relayService.relayPendingEvents()).doesNotThrowAnyException();

        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(first.isProcessed()).isFalse();
        assertThat(first.getNextAttemptAt()).isEqualTo(START.plus(BASE));
        assertThat(second.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-5219 T06: an interrupted wait ends the tick, keeps the interrupt flag and counts no attempt")
    void relayPendingEvents_shouldEndTickWithoutCountingAttempt_whenInterrupted() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        OutboxEventEntity second = row(2L, "EVT_B1");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        interruptedEventTypes.add("EVT_A1");
        givenStore(first, second);

        relayService.relayPendingEvents();

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        assertThat(first.getAttempts()).isZero();
        assertThat(first.getNextAttemptAt()).isNull();
        assertThat(sentCount("EVT_B1")).isZero();
    }

    @Test
    @DisplayName("US-5219 T06: every retry sends the same row: same eventId and same payload")
    void relayPendingEvents_shouldKeepEventIdAndPayload_acrossRetries() {
        OutboxEventEntity notice = offerRow(7L, COURSE_ID);
        UUID eventId = notice.getId();
        String payload = notice.getPayload();
        failingEventTypes.add("CATALOG_OFFER_PUBLISHED");
        givenStore(notice);

        for (int tick = 0; tick < 4; tick++) {
            relayService.relayPendingEvents();
            advanceToRetryTimeOf(notice);
        }

        assertThat(sent).hasSize(4);
        assertThat(sent).extracting(Sent::payload).containsOnly(payload);
        assertThat(sent).extracting(Sent::key).containsOnly(COURSE_ID);
        assertThat(notice.getId()).isEqualTo(eventId);
        assertThat(notice.getPayload()).isEqualTo(payload);
        assertThat(notice.getEventType()).isEqualTo("CATALOG_OFFER_PUBLISHED");
        assertThat(notice.getPayload()).contains("\"eventId\":\"" + eventId + "\"");
    }

    @Test
    @DisplayName("US-5219 T06: a success after some failures marks the row processed and it is not selected again")
    void relayPendingEvents_shouldMarkProcessed_whenSendSucceedsAfterFailures() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        givenStore(first);

        relayService.relayPendingEvents();
        advanceToRetryTimeOf(first);
        relayService.relayPendingEvents();
        assertThat(first.getAttempts()).isEqualTo(2);

        failingEventTypes.clear();
        advanceToRetryTimeOf(first);
        relayService.relayPendingEvents();

        assertThat(first.isProcessed()).isTrue();
        assertThat(first.isFailed()).isFalse();
        assertThat(first.getAttempts()).isEqualTo(2);
        assertThat(sentCount("EVT_A1")).isEqualTo(3);

        clock.advance(BACKOFF_MAX);
        relayService.relayPendingEvents();

        assertThat(sentCount("EVT_A1")).isEqualTo(3);
    }

    @Test
    @DisplayName("US-5219 T06: rows of an order that no longer exists are not grouped together: only the same "
            + "aggregate keeps its order")
    void relayPendingEvents_shouldGroupKeylessRowsByAggregate_notAllTogether() {
        OutboxEventEntity orphanFailing = row(10L, "EVT_X1");
        OutboxEventEntity orphanSameAggregate = row(10L, "EVT_X2");
        OutboxEventEntity orphanOtherAggregate = row(11L, "EVT_Y1");
        failingEventTypes.add("EVT_X1");
        givenStore(orphanFailing, orphanSameAggregate, orphanOtherAggregate);

        relayService.relayPendingEvents();

        assertThat(orphanFailing.getAttempts()).isEqualTo(1);
        assertThat(orphanSameAggregate.isProcessed()).isFalse();
        assertThat(orphanSameAggregate.getAttempts()).isZero();
        assertThat(orphanOtherAggregate.isProcessed()).isTrue();
        assertThat(sent).extracting(Sent::key).containsOnlyNulls();
    }

    @Test
    @DisplayName("US-5219 T06: an offer notice that fails holds back the notices of its course only")
    void relayPendingEvents_shouldBlockOfferNoticesOfSameCourse_only() {
        OutboxEventEntity failing = offerRow(7L, COURSE_ID, "EVT_OFFER_1");
        OutboxEventEntity sameCourse = offerRow(8L, COURSE_ID, "EVT_OFFER_2");
        OutboxEventEntity otherCourse = offerRow(9L, "COURSE_OTHER", "EVT_OFFER_3");
        failingEventTypes.add("EVT_OFFER_1");
        givenStore(failing, sameCourse, otherCourse);

        relayService.relayPendingEvents();

        assertThat(sameCourse.isProcessed()).isFalse();
        assertThat(otherCourse.isProcessed()).isTrue();
        verify(orderRepository, never()).findAllById(any());
    }

    @Test
    @DisplayName("US-5219 T07 CA7: pending metric goes down as rows are processed, but not if they fail")
    void relayPendingEvents_shouldLowerPendingMetric_whenSendSucceeds() {
        // Arrange OutboxMetrics sharing the same mocked repository
        io.micrometer.core.instrument.simple.SimpleMeterRegistry registry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        ar.edu.utn.frc.tup.p4.configs.OutboxMetrics metrics = new ar.edu.utn.frc.tup.p4.configs.OutboxMetrics(outboxEventRepository, registry);
        metrics.registerMetrics();
        io.micrometer.core.instrument.Gauge gauge = registry.find("market.outbox.pending").gauge();

        OutboxEventEntity success1 = row(1L, "EVT_SUCC_1");
        OutboxEventEntity success2 = row(2L, "EVT_SUCC_2");
        OutboxEventEntity failing = row(3L, "EVT_FAIL");
        studentByOrderId.put(1L, STUDENT_ID);
        studentByOrderId.put(2L, "usr-student-002");
        studentByOrderId.put(3L, "usr-student-003");
        failingEventTypes.add("EVT_FAIL");
        givenStore(success1, success2, failing);

        assertThat(gauge.value()).isEqualTo(3.0);

        // Act: first tick
        relayService.relayPendingEvents();

        // Assert: 2 succeeded, 1 failed (so it waits, meaning it is still pending)
        assertThat(gauge.value()).isEqualTo(1.0);
        assertThat(success1.isProcessed()).isTrue();
        assertThat(success2.isProcessed()).isTrue();
        assertThat(failing.isProcessed()).isFalse();
        assertThat(failing.isFailed()).isFalse();

        // Act: exhaust attempts of the failing row
        properties.getRelay().setMaxAttempts(2);
        advanceToRetryTimeOf(failing);
        relayService.relayPendingEvents();

        // Assert: row is now failed, so it no longer counts as pending
        assertThat(failing.isFailed()).isTrue();
        assertThat(gauge.value()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("US-5219 T06: a row deleted while its send failed does not break the tick and releases its key")
    void relayPendingEvents_shouldGoOn_whenFailedRowDisappearedBeforeItIsRecorded() {
        OutboxEventEntity vanishing = row(1L, "EVT_A1");
        OutboxEventEntity behind = row(1L, "EVT_A2");
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        onSend = message -> {
            if (message.is("EVT_A1")) {
                store.remove(vanishing);
            }
        };
        givenStore(vanishing, behind);

        assertThatCode(() -> relayService.relayPendingEvents()).doesNotThrowAnyException();

        assertThat(behind.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-1052 T03: an offer notice is sent keyed by its course, without looking up any order")
    void relayPendingEvents_shouldKeyOfferNoticeByCourse() {
        OutboxEventEntity notice = offerRow(7L, COURSE_ID);
        when(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(any(Limit.class)))
                .thenReturn(List.of(notice));
        when(kafkaTemplate.send(record(MARKET_TOPIC, COURSE_ID, notice.getPayload()))).thenReturn(successFuture());
        when(outboxEventRepository.findById(notice.getId())).thenReturn(java.util.Optional.of(notice));

        relayService.relayPendingEvents();

        verify(kafkaTemplate).send(record(MARKET_TOPIC, COURSE_ID, notice.getPayload()));
        verify(orderRepository, never()).findAllById(any());
        assertThat(notice.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-1052 T03: in a mixed batch each row keeps its own key, even when an order shares the offer's id")
    void relayPendingEvents_shouldKeyEachRowByItsOwnAggregate_inMixedBatch() {
        OutboxEventEntity orderRow = row(1L, "HOLD_CREATE_REQUESTED");
        OutboxEventEntity notice = offerRow(7L, COURSE_ID);
        when(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(any(Limit.class)))
                .thenReturn(List.of(orderRow, notice));
        when(orderRepository.findAllById(any())).thenReturn(
                List.of(orderWithStudent(1L, STUDENT_ID), orderWithStudent(7L, "usr-student-007")));
        when(kafkaTemplate.send(anyRecord())).thenReturn(successFuture());
        when(outboxEventRepository.findById(orderRow.getId())).thenReturn(java.util.Optional.of(orderRow));
        when(outboxEventRepository.findById(notice.getId())).thenReturn(java.util.Optional.of(notice));

        relayService.relayPendingEvents();

        verify(kafkaTemplate).send(record(TOPIC, STUDENT_ID, orderRow.getPayload()));
        verify(kafkaTemplate).send(record(MARKET_TOPIC, COURSE_ID, notice.getPayload()));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<Long>> idsCaptor = ArgumentCaptor.forClass(Iterable.class);
        verify(orderRepository).findAllById(idsCaptor.capture());
        assertThat(idsCaptor.getValue()).containsExactly(1L);
    }

    @Test
    @DisplayName("US-9472 T03: a goal contribution row is sent with its own key and its id is never looked up in "
            + "the orders, even when an order shares it")
    void relayPendingEvents_shouldKeyGoalContributionByItsOwnKey_inMixedBatch() {
        long sharedId = 1L;
        String contributionStudentId = "usr-student-002";
        OutboxEventEntity orderRow = row(sharedId, "EVT_ORDER_HOLD");
        OutboxEventEntity contribution = contributionRow(sharedId, contributionStudentId, "EVT_GOAL_HOLD");
        studentByOrderId.put(sharedId, STUDENT_ID);
        givenStore(orderRow, contribution);

        relayService.relayPendingEvents();

        assertThat(sentKeys()).containsExactly(STUDENT_ID, contributionStudentId);
        assertThat(orderRow.isProcessed()).isTrue();
        assertThat(contribution.isProcessed()).isTrue();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<Long>> idsCaptor = ArgumentCaptor.forClass(Iterable.class);
        verify(orderRepository).findAllById(idsCaptor.capture());
        assertThat(idsCaptor.getValue()).containsExactly(sharedId);
    }

    @Test
    @DisplayName("US-11436 T02: an auction bid row is sent with its student_id:course_id key and its id is never "
            + "looked up in the orders, even when an order shares it")
    void relayPendingEvents_shouldKeyAuctionBidByItsOwnKey_inMixedBatch() {
        long sharedId = 1L;
        OutboxEventEntity orderRow = row(sharedId, "EVT_ORDER_HOLD");
        OutboxEventEntity bid = bidRow(sharedId, STUDENT_ID, "EVT_BID_HOLD");
        studentByOrderId.put(sharedId, STUDENT_ID);
        givenStore(orderRow, bid);

        relayService.relayPendingEvents();

        assertThat(sentKeys()).containsExactly(STUDENT_ID, STUDENT_ID + ":" + COURSE_ID);
        assertThat(bid.isProcessed()).isTrue();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<Long>> idsCaptor = ArgumentCaptor.forClass(Iterable.class);
        verify(orderRepository).findAllById(idsCaptor.capture());
        assertThat(idsCaptor.getValue()).containsExactly(sharedId);
    }

    @Test
    @DisplayName("US-11436 T02: a failing bid holds back the later bids of the same bidder in the course only")
    void relayPendingEvents_shouldBlockBidsOfSameBidderAccount_only() {
        String otherStudentId = "usr-student-002";
        OutboxEventEntity failingBid = bidRow(1L, STUDENT_ID, "EVT_BID_FAILS");
        OutboxEventEntity sameBidder = bidRow(2L, STUDENT_ID, "EVT_BID_SAME");
        OutboxEventEntity otherBidder = bidRow(3L, otherStudentId, "EVT_BID_OTHER");
        failingEventTypes.add("EVT_BID_FAILS");
        givenStore(failingBid, sameBidder, otherBidder);

        relayService.relayPendingEvents();

        assertThat(sentCount("EVT_BID_SAME")).isZero();
        assertThat(sameBidder.isProcessed()).isFalse();
        assertThat(otherBidder.isProcessed()).isTrue();
        verify(orderRepository, never()).findAllById(any());
    }

    @Test
    @DisplayName("US-9472 T03: a failing order row holds back the later goal contribution row of the same "
            + "student only, since both share the student's key")
    void relayPendingEvents_shouldBlockGoalContributionOfSameStudent_only() {
        long orderId = 1L;
        String otherStudentId = "usr-student-002";
        OutboxEventEntity failingOrder = row(orderId, "EVT_ORDER_FAILS");
        OutboxEventEntity sameStudent = contributionRow(7L, STUDENT_ID, "EVT_GOAL_SAME");
        OutboxEventEntity otherStudent = contributionRow(8L, otherStudentId, "EVT_GOAL_OTHER");
        studentByOrderId.put(orderId, STUDENT_ID);
        failingEventTypes.add("EVT_ORDER_FAILS");
        givenStore(failingOrder, sameStudent, otherStudent);

        relayService.relayPendingEvents();

        assertThat(failingOrder.getAttempts()).isEqualTo(1);
        assertThat(sentCount("EVT_GOAL_SAME")).isZero();
        assertThat(sameStudent.isProcessed()).isFalse();
        assertThat(sameStudent.getAttempts()).isZero();
        assertThat(otherStudent.isProcessed()).isTrue();
        assertThat(sent).filteredOn(message -> message.is("EVT_GOAL_OTHER"))
                .extracting(Sent::key).containsExactly(otherStudentId);
    }

    @Test
    @DisplayName("US-1052 T03: a notice whose send failed is resent on a later tick with the same eventId and key")
    void relayPendingEvents_shouldResendSameEventId_afterFailedSend() {
        OutboxEventEntity notice = offerRow(7L, COURSE_ID);
        when(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(any(Limit.class)))
                .thenReturn(List.of(notice));
        when(kafkaTemplate.send(anyRecord())).thenReturn(failedFuture(), successFuture());
        when(outboxEventRepository.findById(notice.getId())).thenReturn(java.util.Optional.of(notice));

        relayService.relayPendingEvents();
        assertThat(notice.isProcessed()).isFalse();
        advanceToRetryTimeOf(notice);
        relayService.relayPendingEvents();

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor = recordCaptor();
        verify(kafkaTemplate, times(2)).send(recordCaptor.capture());
        assertThat(recordCaptor.getAllValues()).extracting(ProducerRecord::topic).containsOnly(MARKET_TOPIC);
        assertThat(recordCaptor.getAllValues()).extracting(ProducerRecord::key).containsOnly(COURSE_ID);
        assertThat(recordCaptor.getAllValues()).extracting(ProducerRecord::value)
                .hasSize(2)
                .allSatisfy(payload -> assertThat(payload).contains("\"eventId\":\"" + notice.getId() + "\""));
        assertThat(notice.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-1051 T03: a purchase notice whose send failed is resent with the same eventId, keyed by "
            + "the student")
    void relayPendingEvents_shouldResendPurchaseNoticeWithSameEventIdAndStudentKey_afterFailedSend() {
        java.util.UUID eventId = java.util.UUID.randomUUID();
        OutboxEventEntity notice = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(eventId)
                .aggregateType(OutboxEventEntity.AGGREGATE_ORDER)
                .aggregateId(42L)
                .topic(MARKET_TOPIC)
                .eventType("PURCHASE_FAILED")
                .payload("{\"eventId\":\"" + eventId + "\",\"eventType\":\"PURCHASE_FAILED\"}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(any(Limit.class)))
                .thenReturn(List.of(notice));
        when(orderRepository.findAllById(any())).thenReturn(List.of(orderWithStudent(42L, STUDENT_ID)));
        when(kafkaTemplate.send(anyRecord())).thenReturn(failedFuture(), successFuture());
        when(outboxEventRepository.findById(eventId)).thenReturn(java.util.Optional.of(notice));

        relayService.relayPendingEvents();
        assertThat(notice.isProcessed()).isFalse();
        advanceToRetryTimeOf(notice);
        relayService.relayPendingEvents();

        verify(kafkaTemplate, times(2)).send(record(MARKET_TOPIC, STUDENT_ID, notice.getPayload()));
        assertThat(notice.isProcessed()).isTrue();
    }

    @Test
    @DisplayName("US-5219 T06: the failed row is saved through the repository in the short transaction")
    void relayPendingEvents_shouldSaveRow_whenRecordingFailure() {
        OutboxEventEntity first = row(1L, "EVT_A1");
        studentByOrderId.put(1L, STUDENT_ID);
        failingEventTypes.add("EVT_A1");
        givenStore(first);

        relayService.relayPendingEvents();

        verify(outboxEventRepository).save(first);
        verify(transactionManager).commit(any(TransactionStatus.class));
    }

    // ---------------------------------------------------------------------------------------------
    // Retry bound of every row, interrupts and closed producer.
    // ---------------------------------------------------------------------------------------------

    private static final String SENT_EVENT = "EVT_RB5";
    private static final String RELEASE = "HOLD_RELEASE_REQUESTED";

    /** An ORDER row of the first test student, with its student key resolved. */
    private OutboxEventEntity orderRow(long orderId, String eventType) {
        studentByOrderId.put(orderId, STUDENT_ID);
        return row(orderId, eventType);
    }

    @Test
    @DisplayName("bounded: a release row of an ORDER aggregate fails at attempt 10 even when the error is transient")
    void relayPendingEvents_shouldFailOrderReleaseAtTheMaximum_whenTransient() {
        OutboxEventEntity release = row(1L, RELEASE);
        release.setAttempts(9);
        studentByOrderId.put(1L, STUDENT_ID);
        transientEventTypes.add(RELEASE);
        givenStore(release);

        relayService.relayPendingEvents();

        assertThat(release.isFailed()).isTrue();
        assertThat(release.getAttempts()).isEqualTo(10);
    }

    @Test
    @DisplayName("RB5: an interrupted ack wait or a Kafka interrupt (direct or wrapped) ends the tick without "
            + "a failed attempt")
    void relayPendingEvents_shouldEndTheTickWithoutAFailure_whenTheSendWasInterrupted() {
        List<Set<String>> variants = List.of(interruptedEventTypes, kafkaInterruptDirectEventTypes,
                kafkaInterruptWrappedEventTypes);
        givenStore();
        for (Set<String> variant : variants) {
            store.clear();
            sent.clear();
            interruptedEventTypes.clear();
            kafkaInterruptDirectEventTypes.clear();
            kafkaInterruptWrappedEventTypes.clear();
            Thread.interrupted();
            OutboxEventEntity first = orderRow(1L, SENT_EVENT);
            OutboxEventEntity second = row(2L, "EVT_B1");
            studentByOrderId.put(2L, "usr-student-002");
            variant.add(SENT_EVENT);
            store.add(first);
            store.add(second);

            relayService.relayPendingEvents();

            assertThat(Thread.currentThread().isInterrupted()).as("flag restored").isTrue();
            assertThat(first.getAttempts()).as("no attempt counted").isZero();
            assertThat(first.isFailed()).isFalse();
            assertThat(first.getNextAttemptAt()).isNull();
            assertThat(sentCount("EVT_B1")).as("tick ended").isZero();
        }
    }

    @Test
    @DisplayName("RB5: a Kafka interrupt exception on a bounded row is an interrupt too, not a failed attempt")
    void relayPendingEvents_shouldTreatAKafkaInterruptAsAnInterrupt_onBoundedRows() {
        OutboxEventEntity create = orderRow(1L, "HOLD_CREATE_REQUESTED");
        create.setAttempts(9);
        kafkaInterruptWrappedEventTypes.add("HOLD_CREATE_REQUESTED");
        givenStore(create);

        relayService.relayPendingEvents();

        assertThat(create.getAttempts()).isEqualTo(9);
        assertThat(create.isFailed()).isFalse();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    @DisplayName("RB5: a closed producer (direct or wrapped) ends the tick with no attempt and no failure, "
            + "for every row")
    void relayPendingEvents_shouldEndTheTickWithoutAFailure_whenTheProducerIsClosed() {
        List<Set<String>> variants = List.of(producerClosedDirectEventTypes, producerClosedWrappedEventTypes);
        givenStore();
        for (Set<String> variant : variants) {
            for (String eventType : List.of(SENT_EVENT, "HOLD_CREATE_REQUESTED")) {
                store.clear();
                sent.clear();
                producerClosedDirectEventTypes.clear();
                producerClosedWrappedEventTypes.clear();
                OutboxEventEntity first = orderRow(1L, eventType);
                first.setAttempts(9);
                OutboxEventEntity second = row(2L, "EVT_B1");
                studentByOrderId.put(2L, "usr-student-002");
                variant.add(eventType);
                store.add(first);
                store.add(second);

                relayService.relayPendingEvents();

                assertThat(first.getAttempts()).as("no attempt counted").isEqualTo(9);
                assertThat(first.isFailed()).as("not failed").isFalse();
                assertThat(first.isProcessed()).isFalse();
                assertThat(first.getNextAttemptAt()).isNull();
                assertThat(sentCount("EVT_B1")).as("tick ended").isZero();
                assertThat(Thread.currentThread().isInterrupted()).as("not an interrupt").isFalse();
            }
        }
    }

    @Test
    @DisplayName("RB5: a closed producer counts once per ended tick, not per pending row")
    void relayPendingEvents_shouldCountTheClosedProducerOncePerTick() {
        OutboxEventEntity first = orderRow(1L, SENT_EVENT);
        OutboxEventEntity second = row(2L, "EVT_B1");
        OutboxEventEntity third = row(3L, "EVT_B2");
        studentByOrderId.put(2L, "usr-student-002");
        studentByOrderId.put(3L, "usr-student-003");
        producerClosedDirectEventTypes.add(SENT_EVENT);
        givenStore(first, second, third);

        relayService.relayPendingEvents();
        assertThat(producerClosedCount()).as("one tick, three pending rows").isEqualTo(1.0);

        relayService.relayPendingEvents();
        assertThat(producerClosedCount()).as("a second ended tick").isEqualTo(2.0);

        producerClosedDirectEventTypes.clear();
        producerClosedWrappedEventTypes.add(SENT_EVENT);
        relayService.relayPendingEvents();
        assertThat(producerClosedCount()).as("wrapped variant").isEqualTo(3.0);
    }

    @Test
    @DisplayName("RB5: an interrupt does not count as a closed producer")
    void relayPendingEvents_shouldNotCountTheClosedProducer_whenTheSendWasInterrupted() {
        interruptedEventTypes.add(SENT_EVENT);
        givenStore(orderRow(1L, SENT_EVENT));

        relayService.relayPendingEvents();

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        assertThat(producerClosedCount()).isZero();
    }

    private double producerClosedCount() {
        return meterRegistry.get("market.outbox.producer_closed").counter().count();
    }

    @Test
    @DisplayName("RB5: a row left pending by a closed producer is sent on the next tick")
    void relayPendingEvents_shouldSendTheRowOnTheNextTick_afterTheProducerWasClosed() {
        OutboxEventEntity pending = orderRow(1L, SENT_EVENT);
        producerClosedDirectEventTypes.add(SENT_EVENT);
        givenStore(pending);

        relayService.relayPendingEvents();
        producerClosedDirectEventTypes.clear();
        relayService.relayPendingEvents();

        assertThat(pending.isProcessed()).isTrue();
        assertThat(pending.isFailed()).isFalse();
    }
}
