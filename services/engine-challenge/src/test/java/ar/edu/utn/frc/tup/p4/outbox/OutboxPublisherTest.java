package ar.edu.utn.frc.tup.p4.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;

/** Verifies new outbox publication behavior at the broker and retry boundary. */
@ExtendWith(MockitoExtension.class)
class OutboxPublisherTest {
    private static final Instant NOW = Instant.parse("2026-09-30T12:00:00Z");
    private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID AGGREGATE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String STUDENT_KEY = "33333333-3333-3333-3333-333333333333";
    private static final String PAYLOAD = "{\"eventId\":\"11111111-1111-1111-1111-111111111111\"}";

    @Mock
    private OutboxEventRepository events;
    @Mock
    private KafkaTemplate<String, String> kafka;

    private OutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new OutboxPublisher(events, kafka, Clock.fixed(NOW, ZoneOffset.UTC),
                mock(PlatformTransactionManager.class), OutboxPublisher.TOPIC_RESULTS);
    }

    @Test
    void publishesThePersistedPayloadWithTheStudentKeyAndStoresTheAcknowledgment() {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        claim(event);
        when(kafka.send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, STUDENT_KEY, PAYLOAD)))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPendingEvents();

        verify(kafka).send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, STUDENT_KEY, PAYLOAD));
        verify(events, times(2)).save(event);
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
        assertThat(event.getPayload()).isEqualTo(PAYLOAD);
        assertThat(event.getPublishedAt()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(event.getLastError()).isNull();
    }

    @Test
    void sendsTheRowOrganizationAsAHeaderWithoutTouchingTheStoredBytes() {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        event.setOrganizationId(TestOrganizations.OTHER);

        ProducerRecord<String, String> record = publisher.record(event);

        assertThat(record.value()).isEqualTo(PAYLOAD);
        assertThat(record.headers().headers(OutboxPublisher.ORGANIZATION_ID)).singleElement()
                .extracting(header -> new String(header.value(), StandardCharsets.UTF_8))
                .isEqualTo(TestOrganizations.OTHER_ID);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void usesAggregateIdWhenThePersistedMessageKeyIsAbsent(String messageKey) {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, messageKey, 0);
        claim(event);
        when(kafka.send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, AGGREGATE_ID.toString(), PAYLOAD)))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPendingEvents();

        verify(kafka).send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, AGGREGATE_ID.toString(), PAYLOAD));
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
    }

    @Test
    void returnsFailedSendsToPendingAndPersistsRetryMetadata() {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        claim(event);
        when(kafka.send(OutboxRecords.anyRecord()))
                .thenThrow(new KafkaException("broker unavailable"));

        publisher.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getLastError()).contains("broker unavailable");
        assertThat(event.getUpdatedAt()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
    }

    @Test
    @SuppressWarnings("unchecked")
    void firstAcknowledgmentTimeoutLeavesThePayloadPendingWithRetryMetadata() throws Exception {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        claim(event);
        CompletableFuture<SendResult<String, String>> acknowledgment = mock(CompletableFuture.class);
        when(kafka.send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, STUDENT_KEY, PAYLOAD))).thenReturn(acknowledgment);
        when(acknowledgment.get(OutboxPublisher.KAFKA_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .thenThrow(new TimeoutException("ack timed out"));

        publisher.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getLastError()).contains("ack timed out");
        assertThat(event.getUpdatedAt()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(event.getPublishedAt()).isNull();
        assertThat(event.getPayload()).isEqualTo(PAYLOAD);
    }

    @ParameterizedTest
    @CsvSource({"1,5", "2,10", "3,20", "6,160", "7,300", "10,300", "61,300", "62,300", "63,300", "64,300", "200,300",
            "2147483647,300"})
    void backoffStartsAtFiveSecondsAndDoublesUpToFiveMinutes(int attempts, long delaySeconds) {
        assertThat(OutboxPublisher.calculateBackoffSeconds(attempts)).isEqualTo(delaySeconds);
    }

    @Test
    void theBackoffNeverOverflowsOrShrinks() {
        long previous = 0;
        for (int attempts = 1; attempts <= 1000; attempts++) {
            long delay = OutboxPublisher.calculateBackoffSeconds(attempts);
            assertThat(delay).isBetween(OutboxPublisher.RETRY_INITIAL_SECONDS, OutboxPublisher.RETRY_MAX_SECONDS)
                    .isGreaterThanOrEqualTo(previous);
            previous = delay;
        }
    }

    @Test
    void aFailedSendSchedulesTheNextAttemptAfterTheBackoff() {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 2);
        claim(event);
        when(kafka.send(OutboxRecords.anyRecord()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("ack timed out")));

        publisher.publishPendingEvents();

        assertThat(event.getPublishAt()).isEqualTo(LocalDateTime.ofInstant(NOW.plusSeconds(20), ZoneOffset.UTC));
    }

    @Test
    void keepsTheEventPendingPastTheAlertThresholdAndCountsTheAlert() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        publisher.setMeters(registry);
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, OutboxPublisher.ALERT_THRESHOLD - 1);
        claim(event);
        when(kafka.send(OutboxRecords.anyRecord()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("ack timed out")));

        publisher.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(event.getAttemptCount()).isEqualTo(OutboxPublisher.ALERT_THRESHOLD);
        assertThat(event.getLastError()).contains("ack timed out");
        assertThat(registry.counter(OutboxPublisher.ALERT_METRIC).count()).isEqualTo(1.0);
    }

    @Test
    void doesNotCountTheAlertBeforeTheThreshold() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        publisher.setMeters(registry);
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, OutboxPublisher.ALERT_THRESHOLD - 2);
        claim(event);
        when(kafka.send(OutboxRecords.anyRecord()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("ack timed out")));

        publisher.publishPendingEvents();

        assertThat(registry.counter(OutboxPublisher.ALERT_METRIC).count()).isZero();
    }

    @Test
    void recoversAStalePublishingClaim() {
        OutboxEventEntity event = event(OutboxEventStatus.PUBLISHING, STUDENT_KEY, 0);
        event.setPublishingStartedAt(LocalDateTime.ofInstant(NOW.minusSeconds(120), ZoneOffset.UTC));
        claim(event);
        when(kafka.send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, STUDENT_KEY, PAYLOAD)))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPendingEvents();

        verify(kafka).send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, STUDENT_KEY, PAYLOAD));
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
    }

    @Test
    void discardsTheOutcomeWhenAnotherPublisherTookOverTheClaim() {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        claim(event);
        OutboxEventEntity takenOver = event(OutboxEventStatus.PUBLISHING, STUDENT_KEY, 0);
        takenOver.setPublishingStartedAt(LocalDateTime.ofInstant(NOW.plusSeconds(1), ZoneOffset.UTC));
        when(events.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(takenOver));
        when(kafka.send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, STUDENT_KEY, PAYLOAD)))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPendingEvents();

        verify(events, times(1)).save(event);
        verify(events, never()).save(takenOver);
        assertThat(takenOver.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHING);
        assertThat(takenOver.getPublishedAt()).isNull();
    }

    @Test
    void skipsEventsWhenSendDeadlineElapsedBeforeDispatch() {
        Clock mutableClock = mock(Clock.class);
        Instant firstTime = NOW;
        Instant secondTime = NOW.plusSeconds(OutboxPublisher.SEND_DEADLINE_SECONDS + 1);
        when(mutableClock.instant()).thenReturn(firstTime, secondTime);
        when(mutableClock.getZone()).thenReturn(ZoneOffset.UTC);

        OutboxPublisher deadlinePublisher = new OutboxPublisher(
                events, kafka, mutableClock, mock(PlatformTransactionManager.class), OutboxPublisher.TOPIC_RESULTS);
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        claim(event);

        deadlinePublisher.publishPendingEvents();

        verify(kafka, never()).send(OutboxRecords.anyRecord());
    }

    @Test
    @SuppressWarnings("unchecked")
    void interruptedSendRestoresThreadInterruptStatusAndRecordsFailure() throws Exception {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        claim(event);
        CompletableFuture<SendResult<String, String>> acknowledgment = mock(CompletableFuture.class);
        when(kafka.send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, STUDENT_KEY, PAYLOAD))).thenReturn(acknowledgment);
        when(acknowledgment.get(OutboxPublisher.KAFKA_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .thenThrow(new InterruptedException("interrupted"));

        publisher.publishPendingEvents();

        assertThat(Thread.interrupted()).isTrue();
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getLastError()).contains("interrupted");
    }

    @Test
    void handlesNullClaimableListGracefully() {
        when(events.lockClaimableSkippingLocked(
                any(LocalDateTime.class), any(LocalDateTime.class),
                eq(OutboxPublisher.DEFAULT_BATCH_SIZE)))
                .thenReturn(null);

        publisher.publishPendingEvents();

        verify(kafka, never()).send(OutboxRecords.anyRecord());
    }

    @Test
    void handlesAnEmptyClaimableBatchWithoutTouchingKafka() {
        when(events.lockClaimableSkippingLocked(
                any(LocalDateTime.class), any(LocalDateTime.class),
                eq(OutboxPublisher.DEFAULT_BATCH_SIZE)))
                .thenReturn(List.of());

        publisher.publishPendingEvents();

        verify(kafka, never()).send(OutboxRecords.anyRecord());
        verify(events, never()).save(any(OutboxEventEntity.class));
    }

    @Test
    void discardsTheBrokerAcknowledgmentWhenTheClaimedRowDisappeared() {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        when(events.lockClaimableSkippingLocked(
                any(LocalDateTime.class), any(LocalDateTime.class),
                eq(OutboxPublisher.DEFAULT_BATCH_SIZE)))
                .thenReturn(List.of(event));
        when(events.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.empty());
        when(kafka.send(OutboxRecords.sent(OutboxPublisher.TOPIC_RESULTS, STUDENT_KEY, PAYLOAD)))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPendingEvents();

        verify(events, times(1)).save(event);
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHING);
        assertThat(event.getPublishedAt()).isNull();
    }

    @Test
    void recordsFailureWithNullExceptionMessageUsesExceptionToString() {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        claim(event);
        when(kafka.send(OutboxRecords.anyRecord()))
                .thenThrow(new RuntimeException((String) null));

        publisher.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getLastError()).contains("java.lang.RuntimeException");
    }

    @Test
    void recordsFailureWhenEventAttemptCountIsNull() {
        OutboxEventEntity event = event(OutboxEventStatus.PENDING, STUDENT_KEY, 0);
        event.setAttemptCount(null);
        claim(event);
        when(kafka.send(OutboxRecords.anyRecord()))
                .thenThrow(new RuntimeException("failed"));

        publisher.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(event.getAttemptCount()).isEqualTo(1);
    }

    private void claim(OutboxEventEntity event) {
        when(events.lockClaimableSkippingLocked(
                any(LocalDateTime.class), any(LocalDateTime.class),
                eq(OutboxPublisher.DEFAULT_BATCH_SIZE)))
                .thenReturn(List.of(event));
        lenient().when(events.findByIdForUpdate(event.getId())).thenReturn(Optional.of(event));
    }

    private OutboxEventEntity event(OutboxEventStatus status, String messageKey, int attempts) {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(EVENT_ID)
                .aggregateType("Attempt")
                .aggregateId(AGGREGATE_ID)
                .messageKey(messageKey)
                .eventType("CHALLENGE_COMPLETED")
                .payload(PAYLOAD)
                .status(status)
                .createdBy(UUID.randomUUID())
                .createdAt(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC))
                .attemptCount(attempts)
                .build();
    }
}
