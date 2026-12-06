package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxEventPublisherTest {

    private static final Instant NOW = Instant.parse("2026-09-25T15:00:05Z");

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final PlatformEventProperties properties = new PlatformEventProperties();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final Clock clock = mock(Clock.class);
    private final OutboxEventPublisher publisher = new OutboxEventPublisher(
            repository, kafka, properties, clock, registry);

    @BeforeEach
    void setUp() {
        properties.getPublisher().setMaxAttempts(2);
        when(clock.instant()).thenReturn(NOW);
        when(repository.findDistinctOrganizationIds()).thenReturn(List.of(TestOrganizations.PRIMARY));
    }

    @Test
    @DisplayName("HU54, contrato v0.5 T5: las rectificaciones salen sin bandera, con la consulta comun")
    void publishesRectificationsWithoutASeparateFlag() {
        final OutboxEventEntity rectified = row("attempt-1", "rectified");
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(rectified));
        when(kafka.send(record("challenges.events", "attempt-1", "rectified")))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPending();

        assertThat(rectified.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PUBLISHED);
        verify(repository).findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                eq(NOW), any(Pageable.class));
    }

    @Test
    @DisplayName("sends the stored envelope as is, keyed, to its topic, and marks the row PUBLISHED")
    void publishesPendingRows() {
        final OutboxEventEntity row = row("attempt-1", "{\"event_type\":\"CHALLENGE_CORRECTED\"}");
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(row));
        when(kafka.send(record("challenges.events", "attempt-1", "{\"event_type\":\"CHALLENGE_CORRECTED\"}")))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPending();

        assertThat(row.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PUBLISHED);
        assertThat(row.getPublishedAt()).isEqualTo(NOW);
        assertThat(row.getAttempts()).isEqualTo(1);
        verify(repository).save(row);
    }

    @Test
    @DisplayName("issue #68: a failure holds back the later events of the same attempt, never overtaking it")
    void aFailureHoldsBackTheSameAttempt() {
        final OutboxEventEntity first = row("attempt-1", "first");
        final OutboxEventEntity second = row("attempt-1", "second");
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        when(kafka.send(withValue("first"))).thenReturn(failed());

        publisher.publishPending();

        assertThat(first.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(second.getAttempts()).isZero();
        verify(kafka, never()).send(withValue("second"));
    }

    @Test
    @DisplayName("INT-04: a row whose predecessor got a backoff from another publisher waits for the next round")
    void aPredecessorBackoffSeenAfterTheLockHoldsTheRow() {
        final OutboxEventEntity successor = row("attempt-1", "successor");
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(successor));
        when(repository.existsWaitingPredecessor(TestOrganizations.PRIMARY, OutboxEventEntity.STATUS_PENDING,
                "attempt-1", successor.getCreatedAt(), NOW)).thenReturn(true);

        publisher.publishPending();

        verify(kafka, never()).send(any(ProducerRecord.class));
        assertThat(successor.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
        assertThat(successor.getAttempts()).isZero();
    }

    @Test
    @DisplayName("issue #68: a failing row does not block the events of other attempts")
    void aFailureDoesNotBlockOtherAttempts() {
        final OutboxEventEntity poisoned = row("attempt-1", "poisoned");
        final OutboxEventEntity sameAttempt = row("attempt-1", "same-attempt");
        final OutboxEventEntity other = row("attempt-2", "other");
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(poisoned, sameAttempt, other));
        when(kafka.send(withValue("poisoned"))).thenReturn(failed());
        when(kafka.send(withValue("other"))).thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPending();

        assertThat(poisoned.getAttempts()).isEqualTo(1);
        assertThat(sameAttempt.getAttempts()).isZero();
        assertThat(other.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PUBLISHED);
        verify(kafka, never()).send(withValue("same-attempt"));
    }

    @Test
    @DisplayName("HU54, contrato v0.5 T4: supera diez fallos sin abandonar ni cambiar la identidad del evento")
    void retriesWithoutLimitAndEventuallyPublishesTheSameEvent() {
        final OutboxEventEntity row = row("attempt-1", "body");
        final UUID originalEventId = row.getEventId();
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(row));
        when(kafka.send(anyRecord())).thenReturn(failed());

        for (int attempt = 1; attempt <= 12; attempt++) {
            publisher.publishPending();
            assertThat(row.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
            assertThat(row.getAttempts()).isEqualTo(attempt);
            assertThat(row.getPublishedAt()).isNull();
            when(clock.instant()).thenReturn(row.getNextAttemptAt());
        }
        when(kafka.send(anyRecord())).thenReturn(CompletableFuture.completedFuture(null));
        publisher.publishPending();

        assertThat(row.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PUBLISHED);
        assertThat(row.getEventId()).isEqualTo(originalEventId);
        assertThat(row.getPayload()).isEqualTo("body");
        assertThat(row.getAttempts()).isEqualTo(13);
    }

    @Test
    @DisplayName("HU54, contrato v0.5 T4: la metrica alerta desde el umbral y el evento sigue pendiente")
    void countsFailuresFromTheAlertThreshold() {
        final OutboxEventEntity row = row("attempt-1", "body");
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(row));
        when(kafka.send(anyRecord())).thenReturn(failed());

        publisher.publishPending();
        assertThat(registry.find(OutboxEventPublisher.FAILED_METRIC).counter()).isNull();
        when(clock.instant()).thenReturn(row.getNextAttemptAt());
        publisher.publishPending();

        assertThat(registry.counter(OutboxEventPublisher.FAILED_METRIC, "eventType", "CHALLENGE_CORRECTED").count())
                .isEqualTo(1.0);
        when(clock.instant()).thenReturn(row.getNextAttemptAt());
        publisher.publishPending();
        assertThat(registry.counter(OutboxEventPublisher.FAILED_METRIC, "eventType", "CHALLENGE_CORRECTED").count())
                .isEqualTo(2.0);
        assertThat(row.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
    }

    @Test
    @DisplayName("HU54, contrato v0.5 T4: un fallo sincrono programa backoff y deja avanzar otras claves")
    void synchronousFailureDoesNotAbortTheBatch() {
        final OutboxEventEntity poisoned = row("attempt-1", "poisoned");
        final OutboxEventEntity other = row("attempt-2", "other");
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                eq(NOW), any(Pageable.class)))
                .thenReturn(List.of(poisoned, other));
        when(kafka.send(withValue("poisoned"))).thenThrow(new IllegalStateException("broker caido"));
        when(kafka.send(withValue("other"))).thenReturn(CompletableFuture.completedFuture(null));

        publisher.publishPending();

        assertThat(poisoned.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
        assertThat(poisoned.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(5));
        assertThat(other.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PUBLISHED);
    }

    @Test
    @DisplayName("HU54 T4: un error sincrono persistente alerta desde el fallo 10 y retiene su clave")
    void permanentSynchronousFailureRemainsObservableWithoutLosingItsSuccessor() {
        properties.getPublisher().setMaxAttempts(10);
        final OutboxEventEntity poisoned = row("attempt-1", "poisoned");
        final OutboxEventEntity successor = row("attempt-1", "later");
        for (int i = 0; i < 8; i++) {
            poisoned.registerFailedAttempt(NOW);
        }
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(poisoned, successor));
        when(kafka.send(withValue("poisoned"))).thenThrow(new IllegalArgumentException("topic invalido"));
        when(clock.instant()).thenReturn(poisoned.getNextAttemptAt());

        publisher.publishPending();
        assertThat(registry.find(OutboxEventPublisher.FAILED_METRIC).counter()).isNull();
        for (int attempt = 10; attempt <= 11; attempt++) {
            when(clock.instant()).thenReturn(poisoned.getNextAttemptAt());
            publisher.publishPending();
            assertThat(poisoned.getAttempts()).isEqualTo(attempt);
            assertThat(poisoned.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
            assertThat(registry.counter(OutboxEventPublisher.FAILED_METRIC, "eventType", "CHALLENGE_CORRECTED").count())
                    .isEqualTo(attempt - 9);
        }
        verify(kafka, never()).send(withValue("later"));
    }

    @Test
    @DisplayName("HU112 CA7: cada evento sale con el header organization_id de su fila")
    void everyRecordCarriesTheOrganizationHeader() {
        final OutboxEventEntity row = row("attempt-1", "{}");
        final ProducerRecord<String, String> record = OutboxEventPublisher.recordOf(row);

        assertThat(new String(record.headers().lastHeader(OutboxEventPublisher.ORGANIZATION_HEADER).value(),
                StandardCharsets.UTF_8)).isEqualTo(TestOrganizations.PRIMARY.toString());
        assertThat(record.topic()).isEqualTo("challenges.events");
        assertThat(record.key()).isEqualTo("attempt-1");
    }

    private static ProducerRecord<String, String> anyRecord() {
        return argThat(record -> true);
    }

    private static ProducerRecord<String, String> withValue(final String value) {
        return argThat(record -> record != null && value.equals(record.value()));
    }

    private static ProducerRecord<String, String> record(final String topic, final String key, final String value) {
        return argThat(record -> record != null && topic.equals(record.topic()) && key.equals(record.key())
                && value.equals(record.value()));
    }

    @Test
    @DisplayName("HU107-CA1 · issue #68: si se interrumpe el hilo esperando el acuse la vuelta termina, sin guardar ni mandar la siguiente")
    @SuppressWarnings("unchecked")
    void interruptionStopsTheRoundWithoutSavingNorSendingTheNextRow() throws Exception {
        final OutboxEventEntity first = row("attempt-1", "first");
        final OutboxEventEntity second = row("attempt-2", "second");
        when(repository.findReadyToPublish(eq(TestOrganizations.PRIMARY), eq(OutboxEventEntity.STATUS_PENDING),
                any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        final CompletableFuture<SendResult<String, String>> interrupted = mock(CompletableFuture.class);
        when(interrupted.get(anyLong(), eq(TimeUnit.SECONDS))).thenThrow(new InterruptedException("stop"));
        when(kafka.send(withValue("first"))).thenReturn(interrupted);

        publisher.publishPending();

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        assertThat(first.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
        assertThat(first.getAttempts()).isZero();
        assertThat(second.getAttempts()).isZero();
        verify(repository, never()).save(any(OutboxEventEntity.class));
        verify(kafka, never()).send(withValue("second"));
    }

    @AfterEach
    void clearInterruptFlag() {
        // Un test que interrumpe el hilo no debe contagiar al siguiente.
        Thread.interrupted();
    }

    private static CompletableFuture<SendResult<String, String>> failed() {
        return CompletableFuture.failedFuture(new IllegalStateException("broker down"));
    }

    private static OutboxEventEntity row(final String key, final String payload) {
        return OutboxEventEntity.builder()
                .outboxId(UUID.randomUUID())
                .eventId(UUID.randomUUID())
                .eventType("CHALLENGE_CORRECTED")
                .organizationId(TestOrganizations.PRIMARY)
                .aggregateType("EVALUATION")
                .aggregateId(UUID.randomUUID().toString())
                .destinationTopic("challenges.events")
                .kafkaKey(key)
                .payload(payload)
                .status(OutboxEventEntity.STATUS_PENDING)
                .attempts(0)
                .createdAt(Instant.parse("2026-09-25T15:00:00Z"))
                .build();
    }
}
