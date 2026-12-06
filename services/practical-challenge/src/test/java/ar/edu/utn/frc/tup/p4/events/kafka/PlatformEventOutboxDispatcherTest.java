package ar.edu.utn.frc.tup.p4.events.kafka;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlatformEventOutboxDispatcherTest {

    private static final UUID ORGANIZATION = UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b");
    private static final String BODY = """
            {"event_id":"550e8400-e29b-41d4-a716-446655440000","event_type":"ATTEMPT_FINALIZED",
             "event_version":1,"timestamp":"2026-10-14T12:00:00Z","producer":"practical-challenge-service",
             "payload":{"attempt_id":"attempt-1","submitted_at":"2026-10-14T12:00:00Z"}}
            """;

    private final PlatformEventOutboxRepository repository = mock(PlatformEventOutboxRepository.class);
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
    private final PlatformEventBusProperties properties = new PlatformEventBusProperties();
    private final OutboxOrganizationGuard organizationGuard = mock(OutboxOrganizationGuard.class);
    private final PlatformEventOutboxEntity row = PlatformEventOutboxEntity.builder().id(1L)
            .messageKey("attempt-1").aggregateType(PlatformEventAggregateType.ATTEMPT)
            .organizationId(ORGANIZATION)
            .topic("challenges.events").eventBody(BODY).build();

    private final MeterRegistry meters = new SimpleMeterRegistry();

    @SuppressWarnings("unchecked")
    private PlatformEventOutboxDispatcher dispatcher() {
        ObjectProvider<MeterRegistry> registry = mock(ObjectProvider.class);
        when(registry.getIfAvailable()).thenReturn(meters);
        when(organizationGuard.matches(any(), any(), any())).thenReturn(true);
        return new PlatformEventOutboxDispatcher(repository, template, properties, organizationGuard, registry);
    }

    private PlatformEventOutboxEntity rowWithAttempts(int attempts) {
        return PlatformEventOutboxEntity.builder().id(1L).messageKey("attempt-1").topic("challenges.events")
                .aggregateType(PlatformEventAggregateType.ATTEMPT).organizationId(ORGANIZATION)
                .eventBody(BODY).attempts(attempts).build();
    }

    @AfterEach
    void clearInterruption() {
        Thread.interrupted();
    }

    @Test
    void aRestartRetriesTheSameStoredBodyAndMarksItOnlyAfterAcknowledgement() {
        when(repository.findPending(any(), any())).thenReturn(List.of(row));
        when(template.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.failedFuture(new IllegalStateException("down")))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher().dispatch();
        verify(repository, never()).markPublished(any(), any());
        dispatcher().dispatch();

        ArgumentCaptor<ProducerRecord> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template, times(2)).send(sent.capture());
        assertThat(sent.getAllValues().get(0).value()).isEqualTo(sent.getAllValues().get(1).value());
        var record = sent.getValue();
        assertThat(record.topic()).isEqualTo("challenges.events");
        assertThat(record.key()).isEqualTo("attempt-1");
        String body = (String) record.value();
        assertThat(body).contains("\"event_id\"", "\"attempt_id\"", "\"organization_id\":\"" + ORGANIZATION + "\"");
        assertThat(record.headers().lastHeader("organization_id").value())
                .isEqualTo(ORGANIZATION.toString().getBytes(StandardCharsets.UTF_8));
        try (var serializer = new StringSerializer()) {
            assertThat(serializer.serialize(record.topic(), body)).isEqualTo(body.getBytes(StandardCharsets.UTF_8));
        }
        var mapper = PlatformEventOutboxService.wireMapper();
        var original = mapper.readTree(BODY);
        var delivered = mapper.readTree(body);
        for (String key : original.propertyNames()) {
            assertThat(delivered.get(key)).isEqualTo(original.get(key));
        }
        assertThat(row.getEventBody()).isEqualTo(BODY);
        verify(repository).markPublished(eq(1L), any());
    }

    @Test
    void brokerTimeoutIsBoundedAndLeavesTheRowPending() {
        properties.setSendTimeoutMs(1);
        when(repository.findPending(any(), any())).thenReturn(List.of(row));
        when(template.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        dispatcher().dispatch();

        verify(repository, never()).markPublished(any(), any());
    }

    @Test
    void databaseFailureAfterAcknowledgementStillPermitsReplay() {
        when(repository.findPending(any(), any())).thenReturn(List.of(row));
        when(template.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
        doThrow(new IllegalStateException("database down"))
                .when(repository).markPublished(any(), any());

        dispatcher().dispatch();

        verify(repository).markPublished(eq(1L), any());
    }

    @Test
    void interruptionStopsTheBatchWithoutAcknowledgingOrSendingFollowingRows() {
        when(repository.findPending(any(), any())).thenReturn(List.of(row, row));
        when(template.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());
        Thread.currentThread().interrupt();

        dispatcher().dispatch();

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        verify(template).send(any(ProducerRecord.class));
        verify(repository, never()).markPublished(any(), any());
    }

    @Test
    void aFailedDeliverySchedulesTheNextAttemptAfterTheInitialWait() {
        when(repository.findPending(any(), any())).thenReturn(List.of(row));
        when(template.send(any(ProducerRecord.class))).thenReturn(failed());
        Instant before = Instant.now();

        dispatcher().dispatch();

        ArgumentCaptor<Instant> next = ArgumentCaptor.forClass(Instant.class);
        verify(repository).markFailed(eq(1L), eq(1), next.capture());
        assertThat(next.getValue()).isBetween(before.plus(Duration.ofSeconds(5)),
                Instant.now().plus(Duration.ofSeconds(5)));
        assertThat(meters.find(PlatformEventOutboxDispatcher.STUCK_EVENTS).counter()).isNull();
    }

    @Test
    void eachFurtherFailureDoublesTheWaitUpToTheCeiling() {
        when(template.send(any(ProducerRecord.class))).thenReturn(failed());
        when(repository.findPending(any(), any())).thenReturn(List.of(rowWithAttempts(2)));
        dispatcher().dispatch();
        when(repository.findPending(any(), any())).thenReturn(List.of(rowWithAttempts(20)));
        Instant before = Instant.now();
        dispatcher().dispatch();

        ArgumentCaptor<Instant> next = ArgumentCaptor.forClass(Instant.class);
        verify(repository).markFailed(eq(1L), eq(3), any());
        verify(repository).markFailed(eq(1L), eq(21), next.capture());
        assertThat(next.getValue()).isBetween(before.plus(Duration.ofMinutes(5)),
                Instant.now().plus(Duration.ofMinutes(5)));
    }

    @Test
    void fromTheTenthFailureEveryFailureIsCountedAsAnAlertAndTheEventStaysPending() {
        when(template.send(any(ProducerRecord.class))).thenReturn(failed());

        when(repository.findPending(any(), any())).thenReturn(List.of(rowWithAttempts(8)));
        dispatcher().dispatch();
        assertThat(meters.find(PlatformEventOutboxDispatcher.STUCK_EVENTS).counter()).isNull();
        when(repository.findPending(any(), any())).thenReturn(List.of(rowWithAttempts(9)));
        dispatcher().dispatch();
        when(repository.findPending(any(), any())).thenReturn(List.of(rowWithAttempts(10)));
        dispatcher().dispatch();

        assertThat(meters.get(PlatformEventOutboxDispatcher.STUCK_EVENTS).counter().count()).isEqualTo(2.0);
        verify(repository, never()).markPublished(any(), any());
    }

    @Test
    void aFailureToSaveTheScheduleDoesNotStopTheBatch() {
        when(repository.findPending(any(), any())).thenReturn(List.of(row, row));
        when(template.send(any(ProducerRecord.class))).thenReturn(failed());
        doThrow(new IllegalStateException("database down")).when(repository).markFailed(any(), anyInt(), any());

        dispatcher().dispatch();

        verify(template, times(2)).send(any(ProducerRecord.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void withoutAMeterRegistryTheAlertOnlyLogs() {
        ObjectProvider<MeterRegistry> none = mock(ObjectProvider.class);
        when(repository.findPending(any(), any())).thenReturn(List.of(rowWithAttempts(15)));
        when(template.send(any(ProducerRecord.class))).thenReturn(failed());

        when(organizationGuard.matches(any(), any(), any())).thenReturn(true);
        new PlatformEventOutboxDispatcher(repository, template, properties, organizationGuard, none).dispatch();

        verify(repository).markFailed(eq(1L), eq(16), any());
    }

    private static CompletableFuture<SendResult<String, String>> failed() {
        return CompletableFuture.failedFuture(new IllegalStateException("down"));
    }

    @Test
    void organizationMismatchLeavesTheEventPending() {
        when(repository.findPending(any(), any())).thenReturn(List.of(row));

        PlatformEventOutboxDispatcher dispatcher = dispatcher();
        when(organizationGuard.matches(row.getAggregateType(), row.getMessageKey(), row.getOrganizationId()))
                .thenReturn(false);
        dispatcher.dispatch();

        verify(template, never()).send(any(ProducerRecord.class));
        verify(repository, never()).markPublished(any(), any());
    }

    @Test
    void anEnvelopeOwnerMismatchNeverReachesKafkaOrAcknowledgement() {
        var mismatched = PlatformEventOutboxEntity.builder().id(2L).messageKey("attempt-1")
                .aggregateType(PlatformEventAggregateType.ATTEMPT).organizationId(ORGANIZATION)
                .topic("challenges.events").eventBody("{\"organization_id\":null}").build();
        when(repository.findPending(any(), any())).thenReturn(List.of(mismatched));

        dispatcher().dispatch();

        verify(template, never()).send(any(ProducerRecord.class));
        verify(repository, never()).markPublished(any(), any());
        verify(repository).markFailed(eq(2L), eq(1), any());
    }

    @Test
    void globalCatalogHasAnExplicitNullAndNoTenantHeader() {
        var catalog = PlatformEventOutboxEntity.builder().id(3L).messageKey("T05_PRACTICES")
                .aggregateType(PlatformEventAggregateType.CATALOG).topic("challenges.events")
                .eventBody("{\"event_type\":\"PARAMETER_CATALOG_DECLARED\"}").build();
        when(repository.findPending(any(), any())).thenReturn(List.of(catalog));
        when(template.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

        dispatcher().dispatch();

        var sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template).send(sent.capture());
        assertThat(sent.getValue().value()).isEqualTo(
                "{\"event_type\":\"PARAMETER_CATALOG_DECLARED\",\"organization_id\":null}");
        assertThat(sent.getValue().headers().lastHeader("organization_id")).isNull();
        verify(repository).markPublished(eq(3L), any());
    }
}
