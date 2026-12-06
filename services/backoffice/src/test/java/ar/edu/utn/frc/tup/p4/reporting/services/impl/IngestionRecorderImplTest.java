package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStage;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionFailure;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionFailureRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class IngestionRecorderImplTest {

    private static final String TEAM = "T03";
    private static final String TOPIC = "challenges.events";
    private static final UUID EVENT_ID = UUID.fromString("18c9d0e1-f2a3-4456-78bc-901234567890");
    private static final Instant TIMESTAMP = Instant.parse("2026-09-19T15:20:00Z");

    @Mock
    private IngestedEventRepository ingestedEventRepository;

    @Mock
    private IngestionCounterRepository ingestionCounterRepository;

    @Mock
    private IngestionCounterInitializer ingestionCounterInitializer;

    @Mock
    private IngestionFailureRepository ingestionFailureRepository;

    @InjectMocks
    private IngestionRecorderImpl ingestionRecorder;

    private static EventEnvelope<JsonNode> envelope(Instant timestamp, String producer, JsonNode payload) {
        return new EventEnvelope<>(EVENT_ID, "CHALLENGE_COMPLETED", 1, timestamp, producer, payload);
    }

    private static JsonNode payload() {
        return JsonNodeFactory.instance.objectNode().put("courseId", "cur-2026-2w2");
    }

    private IngestedEvent recordProcessedAndCaptureEvent(EventEnvelope<JsonNode> envelope) {
        when(ingestionCounterRepository.incrementProcessed(eq(TEAM), any(OffsetDateTime.class))).thenReturn(1);
        ingestionRecorder.record(TEAM, TOPIC, envelope, IngestionOutcome.PROCESSED);
        ArgumentCaptor<IngestedEvent> saved = ArgumentCaptor.forClass(IngestedEvent.class);
        verify(ingestedEventRepository).save(saved.capture());
        return saved.getValue();
    }

    @Test
    @DisplayName("A processed event is stored with the envelope data and adds to the team counter")
    void record_processed_storesEventAndIncrementsProcessed() {
        // GIVEN
        EventEnvelope<JsonNode> envelope = envelope(TIMESTAMP, "tema-03-desafios", payload());

        // WHEN
        IngestedEvent event = recordProcessedAndCaptureEvent(envelope);

        // THEN
        assertEquals(EVENT_ID.toString(), event.getEventId());
        assertEquals(TEAM, event.getSourceTeam());
        assertEquals(TOPIC, event.getTopic());
        assertEquals("CHALLENGE_COMPLETED", event.getEventType());
        assertEquals("tema-03-desafios", event.getProducer());
        assertEquals(OffsetDateTime.ofInstant(TIMESTAMP, ZoneOffset.UTC), event.getOccurredAt());
        assertEquals("{\"courseId\":\"cur-2026-2w2\"}", event.getPayload());
        verify(ingestionCounterRepository).incrementProcessed(TEAM, event.getReceivedAt());
    }

    @Test
    @DisplayName("A processed event already in the history is not stored nor counted again, but recovers its failures")
    void record_processedEventAlreadyStored_keepsTheHistoryAndRecoversItsFailures() {
        // GIVEN
        when(ingestedEventRepository.existsByOrganizationIdAndTopicAndEventId(
                TestOrganizations.ORGANIZATION_ID, TOPIC, EVENT_ID.toString())).thenReturn(true);
        EventEnvelope<JsonNode> stored = envelope(TIMESTAMP, "tema-03-desafios", payload())
                .withOrganizationId(TestOrganizations.ORGANIZATION_ID);

        // WHEN
        ingestionRecorder.record(TEAM, TOPIC, stored, IngestionOutcome.PROCESSED);

        // THEN
        verify(ingestedEventRepository, never()).save(any());
        verify(ingestionCounterRepository, never()).incrementProcessed(anyString(), any());
        // the replay may be the one that finally processes an event that had failed before
        verify(ingestionFailureRepository).markRecovered(eq(TEAM), eq(EVENT_ID.toString()),
                eq(TestOrganizations.ORGANIZATION_ID), any(OffsetDateTime.class),
                eq(IngestionFailureStatus.RECOVERED));
    }

    @Test
    @DisplayName("Recording dead-lettered event increments dead lettered counter")
    void record_firstEventOfTeam_incrementsDeadLettered() {
        // GIVEN
        when(ingestionCounterRepository.incrementDeadLettered(TEAM)).thenReturn(1);

        // WHEN
        ingestionRecorder.record(TEAM, TOPIC, null, IngestionOutcome.DEAD_LETTERED);

        // THEN
        verify(ingestionCounterRepository).incrementDeadLettered(TEAM);
        verify(ingestionCounterRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("A duplicate only adds to duplicates: the event is not stored")
    void record_duplicate_incrementsDuplicatesOnly() {
        // GIVEN
        when(ingestionCounterRepository.incrementDuplicates(TEAM)).thenReturn(1);

        // WHEN
        ingestionRecorder.record(TEAM, TOPIC, envelope(TIMESTAMP, "tema-03-desafios", payload()),
                IngestionOutcome.DUPLICATE);

        // THEN
        verify(ingestionCounterRepository).incrementDuplicates(TEAM);
        verify(ingestedEventRepository, never()).save(any());
        verify(ingestionCounterRepository, never()).incrementProcessed(anyString(), any());
    }

    @Test
    @DisplayName("A dead-lettered event only adds to dead letters, even without an envelope")
    void record_deadLetteredWithoutEnvelope_incrementsDeadLetteredOnly() {
        // GIVEN
        when(ingestionCounterRepository.incrementDeadLettered(TEAM)).thenReturn(1);

        // WHEN
        ingestionRecorder.record(TEAM, TOPIC, null, IngestionOutcome.DEAD_LETTERED);

        // THEN
        verify(ingestionCounterRepository).incrementDeadLettered(TEAM);
        verify(ingestedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("A processed event without an envelope is a programming error")
    void record_processedWithoutEnvelope_throwsIllegalArgument() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class,
                () -> ingestionRecorder.record(TEAM, TOPIC, null, IngestionOutcome.PROCESSED));
        verify(ingestedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("Without a producer timestamp the reception instant is used")
    void record_processedWithoutTimestamp_usesReceptionInstant() {
        // WHEN
        IngestedEvent event = recordProcessedAndCaptureEvent(envelope(null, "tema-03-desafios", payload()));

        // THEN
        assertEquals(event.getReceivedAt(), event.getOccurredAt());
    }

    @Test
    @DisplayName("A legacy envelope without producer is stored as unknown producer and no payload")
    void record_processedWithoutProducerNorPayload_storesUnknownProducer() {
        // WHEN
        IngestedEvent event = recordProcessedAndCaptureEvent(envelope(TIMESTAMP, null, null));

        // THEN
        assertEquals(IngestionRecorderImpl.UNKNOWN_PRODUCER, event.getProducer());
        assertNull(event.getPayload());
    }

    @Test
    @DisplayName("An empty JSON object payload is stored as an empty object")
    void record_processedWithEmptyObjectPayload_storesEmptyJson() {
        // GIVEN
        JsonNode empty = JsonNodeFactory.instance.objectNode();

        // WHEN
        IngestedEvent event = recordProcessedAndCaptureEvent(envelope(TIMESTAMP, "tema-03-desafios", empty));

        // THEN
        assertEquals("{}", event.getPayload());
    }

    @Test
    @DisplayName("A processed event recovers the open failures of its eventId and team")
    void record_processed_marksOpenFailuresOfTheEventAsRecovered() {
        // WHEN
        IngestedEvent event = recordProcessedAndCaptureEvent(envelope(TIMESTAMP, "tema-03-desafios", payload()));

        // THEN
        verify(ingestionFailureRepository).markRecovered(TEAM, EVENT_ID.toString(), event.getOrganizationId(),
                event.getReceivedAt(), IngestionFailureStatus.RECOVERED);
    }

    @Test
    @DisplayName("A dead-lettered failure is stored with its reason and stage, and adds to dead letters")
    void recordFailure_deadLettered_storesRowAndIncrementsDeadLettered() {
        // GIVEN
        when(ingestionCounterRepository.incrementDeadLettered(TEAM)).thenReturn(1);
        IngestionFailureReport report = new IngestionFailureReport(TEAM, "challenges-results-consumer", TOPIC, 2, 41L,
                "user-7", EVENT_ID.toString(), "CHALLENGE_COMPLETED", "tema-03-desafios", TestOrganizations.ORGANIZATION_ID,
                IngestionFailureReason.INVALID_PAYLOAD, "MismatchedInputException at course_id", true, 1);

        // WHEN
        ingestionRecorder.recordFailure(report);

        // THEN
        ArgumentCaptor<IngestionFailure> saved = ArgumentCaptor.forClass(IngestionFailure.class);
        verify(ingestionFailureRepository).save(saved.capture());
        IngestionFailure failure = saved.getValue();
        assertEquals(TEAM, failure.getSourceTeam());
        assertEquals(TOPIC, failure.getTopic());
        assertEquals(2, failure.getKafkaPartition());
        assertEquals(41L, failure.getKafkaOffset());
        assertEquals("user-7", failure.getRecordKey());
        assertEquals(EVENT_ID.toString(), failure.getEventId());
        assertEquals("CHALLENGE_COMPLETED", failure.getEventType());
        assertEquals("tema-03-desafios", failure.getProducer());
        assertEquals("challenges-results-consumer", failure.getConsumer());
        assertEquals(IngestionFailureReason.INVALID_PAYLOAD, failure.getReasonCode());
        assertEquals(IngestionFailureStage.PAYLOAD, failure.getStage());
        assertEquals("MismatchedInputException at course_id", failure.getDetail());
        assertEquals(TestOrganizations.ORGANIZATION_ID, failure.getOrganizationId());
        assertTrue(failure.isDeadLettered());
        assertEquals(1, failure.getAttempts());
        assertEquals(IngestionFailureStatus.FAILED, failure.getStatus());
        assertNotNull(failure.getFailedAt());
        assertNull(failure.getRecoveredAt());
        verify(ingestionCounterRepository).incrementDeadLettered(TEAM);
    }

    @Test
    @DisplayName("A processing failure is stored but never counted as dead-lettered: it did not reach the DLT")
    void recordFailure_processingError_doesNotIncrementDeadLettered() {
        // GIVEN
        IngestionFailureReport report = new IngestionFailureReport(TEAM, "challenges-results-consumer", TOPIC, 0, 7L,
                null, null, null, null, null, IngestionFailureReason.PROCESSING_ERROR, "SQLException (SQLState 08006)", false, 10);

        // WHEN
        ingestionRecorder.recordFailure(report);

        // THEN
        ArgumentCaptor<IngestionFailure> saved = ArgumentCaptor.forClass(IngestionFailure.class);
        verify(ingestionFailureRepository).save(saved.capture());
        assertEquals(IngestionFailureStage.PROCESSING, saved.getValue().getStage());
        assertEquals(10, saved.getValue().getAttempts());
        verify(ingestionCounterRepository, never()).incrementDeadLettered(anyString());
    }

    @Test
    @DisplayName("Values longer than their columns are cut instead of failing the insert")
    void recordFailure_tooLongValues_areCutToTheirColumns() {
        // GIVEN
        when(ingestionCounterRepository.incrementDeadLettered(TEAM)).thenReturn(1);
        String longText = "x".repeat(800);
        IngestionFailureReport report = new IngestionFailureReport(TEAM, "consumer", TOPIC, 0, 0L, longText,
                longText, longText, longText, null, IngestionFailureReason.MALFORMED_ENVELOPE, longText, true, 0);

        // WHEN
        ingestionRecorder.recordFailure(report);

        // THEN
        ArgumentCaptor<IngestionFailure> saved = ArgumentCaptor.forClass(IngestionFailure.class);
        verify(ingestionFailureRepository).save(saved.capture());
        IngestionFailure failure = saved.getValue();
        assertEquals(IngestionRecorderImpl.KEY_LENGTH, failure.getRecordKey().length());
        assertEquals(IngestionRecorderImpl.ENVELOPE_FIELD_LENGTH, failure.getEventId().length());
        assertEquals(IngestionRecorderImpl.ENVELOPE_FIELD_LENGTH, failure.getEventType().length());
        assertEquals(IngestionRecorderImpl.ENVELOPE_FIELD_LENGTH, failure.getProducer().length());
        assertEquals(IngestionFailure.DETAIL_LENGTH, failure.getDetail().length());
        assertEquals(1, failure.getAttempts());
    }

    @Test
    @DisplayName("Increment processed updates counter directly when row exists")
    void record_incrementProcessed_updatesCounterDirectly() {
        // GIVEN
        EventEnvelope<JsonNode> envelope = envelope(TIMESTAMP, "tema-03-desafios", payload());
        when(ingestionCounterRepository.incrementProcessed(eq(TEAM), any(OffsetDateTime.class))).thenReturn(1);

        // WHEN / THEN
        assertDoesNotThrow(() -> ingestionRecorder.record(TEAM, TOPIC, envelope, IngestionOutcome.PROCESSED));
        verify(ingestionCounterRepository).incrementProcessed(eq(TEAM), any(OffsetDateTime.class));
        verifyNoInteractions(ingestionCounterInitializer);
    }

    @Test
    @DisplayName("First event of a new team initializes counter and retries increment")
    void record_firstEventOfNewTeam_initializesCounterAndRetriesIncrement() {
        // GIVEN
        EventEnvelope<JsonNode> envelope = envelope(TIMESTAMP, "tema-03-desafios", payload());
        when(ingestionCounterRepository.incrementProcessed(eq(TEAM), any(OffsetDateTime.class)))
                .thenReturn(0)
                .thenReturn(1);

        // WHEN
        ingestionRecorder.record(TEAM, TOPIC, envelope, IngestionOutcome.PROCESSED);

        // THEN
        verify(ingestionCounterInitializer).ensureCounterExists(TEAM);
        verify(ingestionCounterRepository, times(2)).incrementProcessed(eq(TEAM), any(OffsetDateTime.class));
    }
}
