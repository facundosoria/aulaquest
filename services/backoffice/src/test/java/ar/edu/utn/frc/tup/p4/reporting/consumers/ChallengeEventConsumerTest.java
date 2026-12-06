package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.exceptions.DeadLetterPublishException;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class ChallengeEventConsumerTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());
    private static final String TOPIC = "challenges.events";
    private static final Set<String> T05_TYPES = Set.of("CHALLENGE_COMPLETED");
    private static final String CONSUMER_NAME = "challenges-results-consumer";
    private static final String RESENT_EVENT_ID = "4b1e2c3d-0011-4a5b-8c6d-000000000011";
    private static final String VALID_ENVELOPE = "{"
            + "\"event_id\":\"18c9d0e1-f2a3-4456-78bc-901234567890\","
            + "\"event_type\":\"CHALLENGE_COMPLETED\",\"event_version\":1,"
            + "\"timestamp\":\"2026-09-19T15:20:00Z\",\"producer\":\"tema-03-challenges-service\","
            + "\"payload\":{\"intento_id\":\"int-77412\",\"desafio_id\":\"des-prog4-001\","
            + "\"student_id\":\"alu-9843\",\"course_id\":\"cur-2026-2w2\",\"resultado\":\"APROBADO\","
            + "\"tiempo_resolucion_segundos\":420,\"intentos_realizados\":2,\"uso_tutor_ia\":true,"
            + "\"cantidad_consultas_ia\":3,\"xp_ganada\":240,"
            + "\"parametros_aplicados\":{\"xp_base\":250,\"version_xp_base\":2}}}";
    private static final String LEGACY_ENVELOPE_NO_VERSION = "{"
            + "\"event_id\":\"4b1e2c3d-0001-4a5b-8c6d-000000000001\",\"event_type\":\"CHALLENGE_COMPLETED\","
            + "\"timestamp\":\"2026-09-19T15:20:00Z\",\"producer\":\"tema-03-challenges-service\","
            + "\"payload\":{\"intento_id\":\"int-1\",\"student_id\":\"alu-1\",\"course_id\":\"cur-1\","
            + "\"xp_ganada\":100}}";
    private static final String UNHANDLED_EVENT_TYPE = "{"
            + "\"event_id\":\"4b1e2c3d-0002-4a5b-8c6d-000000000002\",\"event_type\":\"CHALLENGE_STARTED\","
            + "\"timestamp\":\"2026-09-19T15:20:00Z\",\"producer\":\"tema-03-challenges-service\",\"payload\":{}}";
    private static final String CATALOG_ENVELOPE = "{"
            + "\"event_id\":\"4b1e2c3d-0010-4a5b-8c6d-000000000010\",\"event_type\":\"PARAMETER_CATALOG_DECLARED\","
            + "\"event_version\":1,\"timestamp\":\"2026-10-23T12:00:00Z\",\"producer\":\"tema-03-challenges-service\","
            + "\"payload\":{\"owner_microservice\":\"T03_CHALLENGES\",\"catalog_version\":1,\"parameters\":[]}}";
    private static final String ABORTED_ENVELOPE = "{"
            + "\"event_id\":\"4b1e2c3d-0006-4a5b-8c6d-000000000006\",\"event_type\":\"CHALLENGE_ABORTED\","
            + "\"event_version\":1,\"timestamp\":\"2026-10-04T16:05:00Z\","
            + "\"producer\":\"tema-03-challenges-service\","
            + "\"payload\":{\"user_id\":\"alu-1\",\"course_id\":\"cur-1\","
            + "\"result\":{\"status\":null,\"closure_reason\":\"CANCELLED\"}}}";
    private static final String MALFORMED_ENVELOPE = "{ not a json }";
    private static final String MISSING_EVENT_ID = "{\"event_type\":\"CHALLENGE_COMPLETED\","
            + "\"producer\":\"tema-03-challenges-service\",\"payload\":{}}";
    private static final String MISSING_PRODUCER = "{\"event_id\":\"4b1e2c3d-0007-4a5b-8c6d-000000000007\","
            + "\"event_type\":\"CHALLENGE_COMPLETED\",\"event_version\":1,\"timestamp\":\"2026-10-04T15:20:00Z\","
            + "\"payload\":{\"user_id\":\"alu-1\",\"course_id\":\"cur-1\"}}";
    private static final String MALFORMED_PAYLOAD = "{\"event_id\":\"4b1e2c3d-0003-4a5b-8c6d-000000000003\","
            + "\"event_type\":\"CHALLENGE_COMPLETED\",\"producer\":\"tema-03-challenges-service\","
            + "\"payload\":\"not-an-object\"}";
    private static final String NON_UUID_EVENT_ID = "{\"event_id\":\"evt-1\",\"event_type\":\"CHALLENGE_COMPLETED\","
            + "\"event_version\":1,\"timestamp\":\"2026-09-19T15:20:00Z\",\"payload\":{}}";
    private static final String MISSING_EVENT_TYPE = "{\"event_id\":\"4b1e2c3d-0008-4a5b-8c6d-000000000008\","
            + "\"producer\":\"tema-03-challenges-service\",\"payload\":{}}";
    private static final String BLANK_PRODUCER = "{\"event_id\":\"4b1e2c3d-0009-4a5b-8c6d-000000000009\","
            + "\"event_type\":\"CHALLENGE_COMPLETED\",\"event_version\":1,\"timestamp\":\"2026-10-04T15:20:00Z\","
            + "\"producer\":\"   \",\"payload\":{\"user_id\":\"alu-1\",\"course_id\":\"cur-1\"}}";

    @Mock
    private ProcessedEventRegistry processedEventRegistry;

    @Mock
    private KafkaOrganizationResolver organizationResolver;

    @Mock
    private CourseOrganizationGuard courseOrganizationGuard;

    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    @Mock
    private IngestionRecorder ingestionRecorder;

    @Mock
    private RawEnvelopeIngestor rawEnvelopeIngestor;

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    private ChallengeEventConsumer challengeEventConsumer;

    @BeforeEach
    void setUp() {
        lenient().when(organizationResolver.resolve(any(), any()))
                .thenReturn(TestOrganizations.ORGANIZATION_ID);
        lenient().when(courseOrganizationGuard.matchesKnownCourse(any(), any(UUID.class))).thenReturn(true);
        challengeEventConsumer = consumerWithT05(true);
    }

    private ChallengeEventConsumer consumerWithT05(boolean t05Enabled) {
        return new ChallengeEventConsumer(OBJECT_MAPPER, organizationResolver, courseOrganizationGuard,
                processedEventRegistry, deadLetterPublisher, ingestionRecorder,
                new PracticeChallengeIngestor(rawEnvelopeIngestor, t05Enabled, T05_TYPES, meterRegistry),
                meterRegistry);
    }

    private ConsumerRecord<String, String> record(String key, String value) {
        return new ConsumerRecord<>(TOPIC, 0, 0L, key, value);
    }

    private static String envelopeFrom(String producer) {
        return "{\"event_id\":\"4b1e2c3d-0005-4a5b-8c6d-000000000005\",\"event_type\":\"CHALLENGE_COMPLETED\","
                + "\"event_version\":1,\"timestamp\":\"2026-10-04T15:20:00Z\",\"producer\":\"" + producer + "\","
                + "\"payload\":{\"id_user\":\"alu-1\",\"id_course\":\"cur-1\"}}";
    }

    @Test
    @DisplayName("A practice-service record goes to the T05 ingestion and is never counted as T03")
    void onChallengeEvent_practiceProducer_goesToT05() {
        // GIVEN
        ConsumerRecord<String, String> record = record("alu-1", envelopeFrom("tema-05-practice-service"));

        // WHEN
        challengeEventConsumer.onChallengeEvent(record);

        // THEN
        verify(rawEnvelopeIngestor).ingest(record, PracticeChallengeIngestor.SOURCE_TEAM,
                PracticeChallengeIngestor.CONSUMER_NAME, T05_TYPES);
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher);
    }

    @Test
    @DisplayName("With T05 off a practice-service record is dropped without touching the T03 counters")
    void onChallengeEvent_practiceProducerWithT05Off_isDropped() {
        // GIVEN
        ChallengeEventConsumer consumer = consumerWithT05(false);

        // WHEN
        consumer.onChallengeEvent(record("alu-1", envelopeFrom("THEME-05-PRACTICE-SERVICE")));

        // THEN
        verifyNoInteractions(rawEnvelopeIngestor, processedEventRegistry, ingestionRecorder, deadLetterPublisher);
    }

    @Test
    @DisplayName("A challenge engine record is still handled as T03")
    void onChallengeEvent_engineProducer_staysT03() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", envelopeFrom("THEME-02-CHALLENGE-ENGINE")));

        // THEN
        verify(ingestionRecorder).record(eq("T03"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
        verifyNoInteractions(rawEnvelopeIngestor);
    }

    @Test
    @DisplayName("A record of the engine's current producer is handled as T03")
    void onChallengeEvent_currentEngineProducer_staysT03() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", envelopeFrom("tema-03-challenges-service")));

        // THEN
        verify(ingestionRecorder).record(eq("T03"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A record of an unknown producer is skipped by cause: not counted as T03 and not dead-lettered")
    void onChallengeEvent_unknownProducer_isSkippedAndCounted() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", envelopeFrom("tema-10-roadmap-service")));

        // THEN
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher, rawEnvelopeIngestor);
        assertThat(meterRegistry.get(RawEnvelopeIngestor.DROPPED_METRIC)
                .tag("source", ChallengeEventConsumer.SOURCE_TEAM)
                .tag("reason", "producer_not_accepted").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    @DisplayName("A CHALLENGE_ABORTED is recorded as processed for T03 and never dead-lettered")
    void onChallengeEvent_challengeAborted_recordsProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", ABORTED_ENVELOPE));

        // THEN
        verify(processedEventRegistry).shouldProcess(TestOrganizations.ORGANIZATION_ID,
                "4b1e2c3d-0006-4a5b-8c6d-000000000006", "CHALLENGE_ABORTED", TOPIC, CONSUMER_NAME);
        verify(ingestionRecorder).record(eq("T03"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
        verify(deadLetterPublisher, never()).publish(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("An envelope without producer cannot be attributed: sent to the DLT, never reaches the registry")
    void onChallengeEvent_missingProducer_sendsToDlt() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", MISSING_PRODUCER));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, "alu-1", MISSING_PRODUCER, "envelope without producer");
        verify(ingestionRecorder).recordFailure(argThat(report -> "T03".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MISSING_PRODUCER));
        verifyNoInteractions(processedEventRegistry, rawEnvelopeIngestor);
    }

    @Test
    @DisplayName("An envelope without eventType is sent to the DLT, never reaches the registry")
    void onChallengeEvent_missingEventType_sendsToDlt() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", MISSING_EVENT_TYPE));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, "alu-1", MISSING_EVENT_TYPE,
                "envelope without eventId/eventType");
        verify(ingestionRecorder).recordFailure(argThat(report -> "T03".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MISSING_IDENTIFIERS));
        verifyNoInteractions(processedEventRegistry, rawEnvelopeIngestor);
    }

    @Test
    @DisplayName("A blank producer cannot be attributed: sent to the DLT, never reaches the registry")
    void onChallengeEvent_blankProducer_sendsToDlt() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", BLANK_PRODUCER));

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, "alu-1", BLANK_PRODUCER, "envelope without producer");
        verify(ingestionRecorder).recordFailure(argThat(report -> "T03".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MISSING_PRODUCER));
        verifyNoInteractions(processedEventRegistry, rawEnvelopeIngestor);
    }

    @Test
    @DisplayName("The engine producer is matched ignoring case and surrounding blanks")
    void isEngineProducer_variants_matchOnlyTheEngine() {
        // WHEN & THEN
        assertThat(ChallengeEventConsumer.isEngineProducer(" TEMA-03-CHALLENGES-SERVICE ")).isTrue();
        assertThat(ChallengeEventConsumer.isEngineProducer("THEME-02-CHALLENGE-ENGINE")).isTrue();
        assertThat(ChallengeEventConsumer.isEngineProducer(null)).isFalse();
        assertThat(ChallengeEventConsumer.isEngineProducer("tema-03-desafios")).isFalse();
    }

    @Test
    @DisplayName("A valid CHALLENGE_COMPLETED envelope is evaluated by the idempotency registry")
    void onChallengeEvent_validChallengeCompleted_evaluatesIdempotency() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-9843", VALID_ENVELOPE));

        // THEN
        verify(processedEventRegistry)
                .shouldProcess(TestOrganizations.ORGANIZATION_ID,
                        "18c9d0e1-f2a3-4456-78bc-901234567890", "CHALLENGE_COMPLETED", TOPIC, CONSUMER_NAME);
    }

    @Test
    @DisplayName("A duplicate eventId is discarded without throwing")
    void onChallengeEvent_duplicateEventId_doesNotThrow() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(false);

        // WHEN & THEN
        assertThatCode(() -> challengeEventConsumer.onChallengeEvent(record("alu-9843", VALID_ENVELOPE)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("An envelope without eventVersion (legacy 5-field format) is still accepted")
    void onChallengeEvent_envelopeWithoutEventVersion_doesNotThrow() {
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        assertThatCode(() -> challengeEventConsumer.onChallengeEvent(record("alu-1", LEGACY_ENVELOPE_NO_VERSION)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("An unhandled eventType is logged and does not throw")
    void onChallengeEvent_unhandledEventType_doesNotThrow() {
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        assertThatCode(() -> challengeEventConsumer.onChallengeEvent(record("alu-1", UNHANDLED_EVENT_TYPE)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("A malformed envelope is logged, sent to the DLT and never reaches the registry")
    void onChallengeEvent_malformedEnvelope_doesNotReachTheRegistry() {
        assertThatCode(() -> challengeEventConsumer.onChallengeEvent(record(null, MALFORMED_ENVELOPE)))
                .doesNotThrowAnyException();
        verifyNoInteractions(processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq((String) null), eq(MALFORMED_ENVELOPE), anyString());
    }

    @Test
    @DisplayName("An envelope missing eventId is logged, sent to the DLT and never reaches the registry")
    void onChallengeEvent_missingEventId_doesNotReachTheRegistry() {
        assertThatCode(() -> challengeEventConsumer.onChallengeEvent(record(null, MISSING_EVENT_ID)))
                .doesNotThrowAnyException();
        verifyNoInteractions(processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq((String) null), eq(MISSING_EVENT_ID), anyString());
    }

    @Test
    @DisplayName("A payload that cannot be mapped to ChallengeCompletedPayload is logged, sent to the DLT "
            + "and does not throw")
    void onChallengeEvent_malformedPayload_sendsToDlt() {
        assertThatCode(() -> challengeEventConsumer.onChallengeEvent(record("alu-1", MALFORMED_PAYLOAD)))
                .doesNotThrowAnyException();
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), eq(MALFORMED_PAYLOAD), anyString());
    }

    @Test
    @DisplayName("A valid event is never sent to the DLT")
    void onChallengeEvent_validEvent_neverSendsToDlt() {
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        challengeEventConsumer.onChallengeEvent(record("alu-9843", VALID_ENVELOPE));
        verify(deadLetterPublisher, never()).publish(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("A valid CHALLENGE_COMPLETED is recorded as processed for T03")
    void onChallengeEvent_validChallengeCompleted_recordsProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-9843", VALID_ENVELOPE));

        // THEN
        verify(ingestionRecorder).record(eq("T03"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("An unhandled eventType is still recorded as processed: it was received and accepted")
    void onChallengeEvent_unhandledEventType_recordsProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", UNHANDLED_EVENT_TYPE));

        // THEN
        verify(ingestionRecorder).record(eq("T03"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A duplicate eventId is recorded as duplicate and never as processed")
    void onChallengeEvent_duplicateEventId_recordsDuplicate() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(false);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-9843", VALID_ENVELOPE));

        // THEN
        verify(ingestionRecorder).record(eq("T03"), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A malformed envelope is recorded as dead-lettered without an envelope")
    void onChallengeEvent_malformedEnvelope_recordsDeadLettered() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record(null, MALFORMED_ENVELOPE));

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> "T03".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MALFORMED_ENVELOPE));
    }

    @Test
    @DisplayName("An envelope missing eventId is recorded as dead-lettered")
    void onChallengeEvent_missingEventId_recordsDeadLettered() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record(null, MISSING_EVENT_ID));

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> "T03".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MISSING_IDENTIFIERS));
    }

    @Test
    @DisplayName("A payload that cannot be mapped is recorded as dead-lettered, not as processed")
    void onChallengeEvent_malformedPayload_recordsDeadLetteredOnly() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", MALFORMED_PAYLOAD));

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> "T03".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.INVALID_PAYLOAD));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("An unusable payload is dead-lettered before its eventId is reserved, so a fixed resend is processed")
    void onChallengeEvent_malformedPayload_neverReservesTheEventId() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", MALFORMED_PAYLOAD));

        // THEN
        verify(processedEventRegistry, never()).shouldProcess(any(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("An eventId that is not a UUID breaks the contract: sent to the DLT, never reaches the registry")
    void onChallengeEvent_nonUuidEventId_sendsToDlt() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", NON_UUID_EVENT_ID));

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), eq(NON_UUID_EVENT_ID), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> "T03".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MALFORMED_ENVELOPE));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("A failed DLT publish propagates, so the transaction rolls back and the offset is not committed")
    void onChallengeEvent_dltPublishFails_propagates() {
        // GIVEN
        doThrow(new DeadLetterPublishException("challenges.events.DLT", new IllegalStateException("broker down")))
                .when(deadLetterPublisher).publish(anyString(), any(), anyString(), anyString());

        // WHEN / THEN
        assertThatThrownBy(() -> challengeEventConsumer.onChallengeEvent(record("alu-1", MALFORMED_PAYLOAD)))
                .isInstanceOf(DeadLetterPublishException.class);
    }

    @Test
    @DisplayName("A blank producer is not the engine")
    void isEngineProducer_blank_returnsFalse() {
        assertThat(ChallengeEventConsumer.isEngineProducer("   ")).isFalse();
    }

    @Test
    @DisplayName("An engine producer written in upper case with blanks is still handled as T03")
    void onChallengeEvent_engineProducerWithSpacesAndCase_staysT03() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", envelopeFrom("  TEMA-03-CHALLENGES-SERVICE  ")));

        // THEN
        verify(ingestionRecorder).record(eq("T03"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A catalog declaration of T03 is skipped before the registry and the counters")
    void onChallengeEvent_catalogDeclaration_isSkippedBeforeAnyIngestionWork() {
        // GIVEN
        ConsumerRecord<String, String> catalogRecord = record("T03_CHALLENGES", CATALOG_ENVELOPE);

        // WHEN
        challengeEventConsumer.onChallengeEvent(catalogRecord);

        // THEN
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher, rawEnvelopeIngestor);
    }

    @Test
    @DisplayName("A CHALLENGE_COMPLETED without payload is dead-lettered as INVALID_PAYLOAD before its eventId is reserved")
    void onChallengeEvent_missingPayload_deadLettersAsInvalidPayload() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", completedWithPayload(null)));

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), anyString(), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.INVALID_PAYLOAD
                && ChallengeEventConsumer.MISSING_PAYLOAD.equals(report.detail())
                && TestOrganizations.ORGANIZATION_ID.equals(report.organizationId())));
        verifyNoInteractions(processedEventRegistry);
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("A CHALLENGE_COMPLETED with a JSON null payload is dead-lettered as INVALID_PAYLOAD before its eventId is reserved")
    void onChallengeEvent_nullPayload_deadLettersAsInvalidPayload() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", completedWithPayload("null")));

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), anyString(), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.INVALID_PAYLOAD
                && ChallengeEventConsumer.MISSING_PAYLOAD.equals(report.detail())));
        verifyNoInteractions(processedEventRegistry);
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("After a null payload, the fixed resend with the same eventId is processed")
    void onChallengeEvent_nullPayloadThenFixedResend_processesTheResend() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        challengeEventConsumer.onChallengeEvent(record("alu-1", completedWithPayload("null")));

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1",
                completedWithPayload("{\"student_id\":\"alu-1\",\"course_id\":\"cur-1\"}")));

        // THEN
        verify(processedEventRegistry).shouldProcess(TestOrganizations.ORGANIZATION_ID, RESENT_EVENT_ID,
                "CHALLENGE_COMPLETED", TOPIC, CONSUMER_NAME);
        verify(ingestionRecorder).record(eq("T03"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("The failure detail of an unusable payload never carries the values of the payload")
    void onChallengeEvent_payloadWithSensitiveValue_keepsOnlyASafeDiagnostic() {
        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1",
                completedWithPayload("{\"tiempo_resolucion_segundos\":\"alumno@example.com\"}")));

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.INVALID_PAYLOAD
                && !report.detail().contains("alumno@example.com")
                && report.detail().contains("tiempo_resolucion_segundos")));
    }

    @Test
    @DisplayName("An event whose organization does not match its trusted context is a failure without organization")
    void onChallengeEvent_untrustedOrganization_recordsMismatchWithoutOrganization() {
        // GIVEN
        when(organizationResolver.resolve(any(), any()))
                .thenThrow(new IllegalArgumentException("Event organization does not match its Kafka header"));

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-9843", VALID_ENVELOPE));

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-9843"), eq(VALID_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH
                && report.organizationId() == null && report.deadLettered()));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("An event whose course belongs to another organization is a failure without organization")
    void onChallengeEvent_courseOfAnotherOrganization_recordsMismatchWithoutOrganization() {
        // GIVEN
        when(courseOrganizationGuard.matchesKnownCourse(any(), any(UUID.class))).thenReturn(false);

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-9843", VALID_ENVELOPE));

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH
                && report.organizationId() == null));
        verifyNoInteractions(processedEventRegistry);
    }

    private static String completedWithPayload(String payload) {
        return "{\"event_id\":\"" + RESENT_EVENT_ID + "\",\"event_type\":\"CHALLENGE_COMPLETED\","
                + "\"event_version\":1,\"timestamp\":\"2026-10-04T15:20:00Z\","
                + "\"producer\":\"tema-03-challenges-service\""
                + (payload == null ? "" : ",\"payload\":" + payload) + "}";
    }

    @Test
    @DisplayName("A catalog declaration without organization is skipped before the organization is resolved")
    void onChallengeEvent_catalogDeclaration_isSkippedWithoutResolvingOrganization() {
        // GIVEN
        ConsumerRecord<String, String> catalogRecord = record("T03_CHALLENGES", CATALOG_ENVELOPE);

        // WHEN
        challengeEventConsumer.onChallengeEvent(catalogRecord);

        // THEN
        verifyNoInteractions(organizationResolver);
    }

    @Test
    @DisplayName("A rejected organization context goes to the DLT with the real cause")
    void onChallengeEvent_organizationRejected_deadLettersWithCause() {
        // GIVEN
        when(organizationResolver.resolve(any(), any()))
                .thenThrow(new IllegalArgumentException("Event organization is unknown or suspended"));

        // WHEN
        challengeEventConsumer.onChallengeEvent(record("alu-1", VALID_ENVELOPE));

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("alu-1"), eq(VALID_ENVELOPE),
                eq("event organization does not match its trusted context: "
                        + "Event organization is unknown or suspended"));
        verifyNoInteractions(processedEventRegistry);
    }

}
