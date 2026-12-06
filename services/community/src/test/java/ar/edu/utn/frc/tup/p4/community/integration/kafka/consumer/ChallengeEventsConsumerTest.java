package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeClosureCommand;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeClosureService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.kafka.support.Acknowledgment;

class ChallengeEventsConsumerTest {

    private static final String TOPIC = "challenges.events";
    private static final String PRODUCER = "tema-03-challenges-service";
    private static final String CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";
    private static final String ATTEMPT_EXPIRED = "ATTEMPT_EXPIRED";
    private static final String CHALLENGE_ABORTED = "CHALLENGE_ABORTED";

    private static final UUID USER_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID CHALLENGE_ID = UUID.fromString("e5f6a7b8-8888-4c9d-8e0f-000000000070");
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f");
    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;
    private static final UUID OTHER_ORGANIZATION_ID = TestOrganizations.OTHER_ORGANIZATION_ID;
    private static final String TIMESTAMP = "2026-10-21T18:00:00Z";
    private static final Instant CLOSED_AT = Instant.parse(TIMESTAMP);

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private ChallengeClosureService challengeClosureService;
    private CohortCommunityService cohortCommunityService;
    private Acknowledgment acknowledgment;
    private ChallengeEventsConsumer consumer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        processedEventRepository = mock(ProcessedEventRepository.class);
        challengeClosureService = mock(ChallengeClosureService.class);
        cohortCommunityService = mock(CohortCommunityService.class);
        acknowledgment = mock(Acknowledgment.class);
        consumer = new ChallengeEventsConsumer(
                objectMapper, processedEventRepository, challengeClosureService,
                cohortCommunityService, PRODUCER);
    }

    private static Map<String, Object> payload() {
        final Map<String, Object> body = new HashMap<>();
        body.put("id_user", USER_ID.toString());
        body.put("challenge_id", CHALLENGE_ID.toString());
        body.put("id_course", COHORT_ID.toString());
        return body;
    }

    private String envelopeJson(final String eventId,
                                final String eventType,
                                final Map<String, Object> body,
                                final String producer,
                                final Integer version,
                                final String timestamp) throws Exception {
        return envelopeJson(eventId, eventType, body, producer, version, timestamp, ORGANIZATION_ID);
    }

    private String envelopeJson(final String eventId,
                                final String eventType,
                                final Map<String, Object> body,
                                final String producer,
                                final Integer version,
                                final String timestamp,
                                final UUID organizationId) throws Exception {
        final Envelope envelope = new Envelope(
                eventId,
                eventType,
                version,
                timestamp,
                producer,
                objectMapper.valueToTree(body),
                organizationId);
        return objectMapper.writeValueAsString(envelope);
    }

    private String envelopeJson(final String eventType, final Map<String, Object> body) throws Exception {
        return envelopeJson(UUID.randomUUID().toString(), eventType, body, PRODUCER, 1, TIMESTAMP);
    }

    private static ChallengeClosureCommand closure(
            final UUID organizationId, final Instant closedAt, final String eventType) {
        return new ChallengeClosureCommand(
                USER_ID, CHALLENGE_ID, COHORT_ID, organizationId, closedAt, eventType);
    }

    @Test
    @DisplayName("CHALLENGE_COMPLETED registra el cierre del desafio, deduplica y confirma offset")
    void challengeCompletedRecordsClosureAndAcknowledges() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        when(challengeClosureService.processClosure(UUID.fromString(eventId), TOPIC,
                closure(ORGANIZATION_ID, CLOSED_AT, CHALLENGE_COMPLETED)))
                .thenReturn(true);

        final String record = envelopeJson(eventId, CHALLENGE_COMPLETED, payload(), PRODUCER, 1, TIMESTAMP);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService).processClosure(UUID.fromString(eventId), TOPIC,
                closure(ORGANIZATION_ID, CLOSED_AT, CHALLENGE_COMPLETED));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("CHALLENGE_COMPLETED conserva la organización del evento al validar y persistir")
    void challengeCompletedUsesEventOrganization() throws Exception {
        final UUID eventId = UUID.randomUUID();
        when(challengeClosureService.processClosure(eventId, TOPIC,
                closure(OTHER_ORGANIZATION_ID, CLOSED_AT, CHALLENGE_COMPLETED))).thenReturn(true);

        final String record = envelopeJson(eventId.toString(), CHALLENGE_COMPLETED, payload(),
                PRODUCER, 1, TIMESTAMP, OTHER_ORGANIZATION_ID);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(cohortCommunityService).validateEventOrganization(COHORT_ID, OTHER_ORGANIZATION_ID);
        verify(processedEventRepository).exists(eventId, TOPIC, OTHER_ORGANIZATION_ID);
        verify(challengeClosureService).processClosure(eventId, TOPIC,
                closure(OTHER_ORGANIZATION_ID, CLOSED_AT, CHALLENGE_COMPLETED));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Rechaza un organization_id de Kafka que contradice el envelope")
    void conflictingOrganizationHeaderIsRejected() throws Exception {
        final String record = envelopeJson(UUID.randomUUID().toString(), CHALLENGE_COMPLETED, payload(),
                PRODUCER, 1, TIMESTAMP, OTHER_ORGANIZATION_ID);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment, ORGANIZATION_ID.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("organization_id values differ");

        verify(challengeClosureService, never()).processClosure(
                any(), any(), any());
    }

    @Test
    @DisplayName("Timestamp sin offset se parsea asumiendo UTC")
    void timestampWithoutOffsetParsesAsUtc() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        final String record = envelopeJson(eventId, CHALLENGE_COMPLETED, payload(), PRODUCER, 1, "2026-10-21T18:00:00");
        consumer.handle(record, TOPIC, acknowledgment);

        final Instant expectedInstant = Instant.parse("2026-10-21T18:00:00Z");
        verify(challengeClosureService).processClosure(UUID.fromString(eventId), TOPIC,
                closure(ORGANIZATION_ID, expectedInstant, CHALLENGE_COMPLETED));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Timestamp con 'z' minuscula se parsea correctamente como UTC")
    void timestampWithLowercaseZParsesAsUtc() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        final String record = envelopeJson(eventId, CHALLENGE_COMPLETED, payload(), PRODUCER, 1, "2026-10-21T18:00:00z");
        consumer.handle(record, TOPIC, acknowledgment);

        final Instant expectedInstant = Instant.parse("2026-10-21T18:00:00Z");
        verify(challengeClosureService).processClosure(UUID.fromString(eventId), TOPIC,
                closure(ORGANIZATION_ID, expectedInstant, CHALLENGE_COMPLETED));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Timestamp con offset sin dos puntos (+0300) se parsea correctamente")
    void timestampWithOffsetWithoutColonParsesCorrectly() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        final String record = envelopeJson(eventId, CHALLENGE_COMPLETED, payload(), PRODUCER, 1, "2026-10-21T18:00:00+0300");
        consumer.handle(record, TOPIC, acknowledgment);

        final Instant expectedInstant = Instant.parse("2026-10-21T15:00:00Z");
        verify(challengeClosureService).processClosure(UUID.fromString(eventId), TOPIC,
                closure(ORGANIZATION_ID, expectedInstant, CHALLENGE_COMPLETED));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Evento duplicado con payload malformado se ignora y confirma sin lanzar excepcion")
    void duplicateEventWithMalformedPayloadIsIgnoredAndAcknowledged() throws Exception {
        final UUID eventUuid = UUID.randomUUID();
        when(processedEventRepository.exists(eventUuid, TOPIC, ORGANIZATION_ID)).thenReturn(true);

        final Map<String, Object> malformedBody = new HashMap<>();
        malformedBody.put("id_user", "invalid-uuid");

        final String record = envelopeJson(eventUuid.toString(), CHALLENGE_COMPLETED, malformedBody,
                PRODUCER, 1, "not-a-timestamp");
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("ATTEMPT_EXPIRED invalida la evaluacion de liberacion sin registrar cierre (D18)")
    void attemptExpiredInvalidatesReleaseWithoutRecordingClosure() throws Exception {
        final String record = envelopeJson(ATTEMPT_EXPIRED, payload());
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(challengeClosureService).invalidateEvaluation(COHORT_ID, CHALLENGE_ID);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un ATTEMPT_EXPIRED ya procesado no vuelve a invalidar la evaluacion")
    void duplicateAttemptExpiredIsNotReprocessed() throws Exception {
        final UUID eventId = UUID.randomUUID();
        when(processedEventRepository.exists(eventId, TOPIC, ORGANIZATION_ID)).thenReturn(true);

        final String record = envelopeJson(eventId.toString(), ATTEMPT_EXPIRED, payload(), PRODUCER, 1, TIMESTAMP);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).invalidateEvaluation(any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Payload con id_user de tipo no textual lanza IllegalArgumentException")
    void nonTextualUserIdThrowsIllegalArgumentException() throws Exception {
        final Map<String, Object> body = new HashMap<>();
        body.put("id_user", 12345);
        body.put("challenge_id", CHALLENGE_ID.toString());
        body.put("id_course", COHORT_ID.toString());

        final String record = envelopeJson(CHALLENGE_COMPLETED, body);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("with non-textual id_user");
    }

    @Test
    @DisplayName("CHALLENGE_ABORTED invalida la evaluacion de liberacion sin registrar cierre")
    void challengeAbortedInvalidatesReleaseWithoutRecordingClosure() throws Exception {
        final String record = envelopeJson(CHALLENGE_ABORTED, payload());
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(challengeClosureService).invalidateEvaluation(COHORT_ID, CHALLENGE_ID);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("CHALLENGE_ABORTED valida la organizacion de la cohorte antes de invalidar")
    void challengeAbortedValidatesOrganization() throws Exception {
        final String record = envelopeJson(UUID.randomUUID().toString(), CHALLENGE_ABORTED, payload(),
                PRODUCER, 1, TIMESTAMP, OTHER_ORGANIZATION_ID);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(cohortCommunityService).validateEventOrganization(COHORT_ID, OTHER_ORGANIZATION_ID);
        verify(challengeClosureService).invalidateEvaluation(COHORT_ID, CHALLENGE_ID);
    }

    @Test
    @DisplayName("Cualquier otro tipo de evento se ignora y se confirma")
    void otherEventTypesAreIgnored() throws Exception {
        final String record = envelopeJson("CHALLENGE_STARTED", payload());
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un evento global sin organization_id (PARAMETER_CATALOG_DECLARED) se confirma sin fallar")
    void globalEventWithoutOrganizationIsSkipped() throws Exception {
        final String record = envelopeJson(UUID.randomUUID().toString(), "PARAMETER_CATALOG_DECLARED",
                payload(), PRODUCER, 1, TIMESTAMP, null);

        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("CHALLENGE_COMPLETED sin organization_id sigue rechazandose")
    void challengeCompletedWithoutOrganizationIsRejected() throws Exception {
        final String record = envelopeJson(UUID.randomUUID().toString(), CHALLENGE_COMPLETED,
                payload(), PRODUCER, 1, TIMESTAMP, null);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("organization_id");
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Evento de otro productor se descarta y confirma sin efectos")
    void eventFromOtherProducerIsDiscarded() throws Exception {
        final String record = envelopeJson(UUID.randomUUID().toString(), CHALLENGE_COMPLETED, payload(),
                "tema-99-otro-service", 1, TIMESTAMP);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Evento con version inesperada se descarta y confirma sin efectos")
    void eventWithUnexpectedVersionIsDiscarded() throws Exception {
        final String record = envelopeJson(UUID.randomUUID().toString(), CHALLENGE_COMPLETED, payload(),
                PRODUCER, 2, TIMESTAMP);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un event_id ya procesado no vuelve a registrarse ni marcarse")
    void duplicateEventIdIsNotReprocessed() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        when(challengeClosureService.processClosure(any(), any(), any())).thenReturn(false);

        final String record = envelopeJson(eventId, CHALLENGE_COMPLETED, payload(), PRODUCER, 1, TIMESTAMP);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Si el servicio falla, no se confirma el offset para que el broker reintente")
    void failedRecordingIsRetried() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        doThrow(new RuntimeException("Database error"))
                .when(challengeClosureService).processClosure(any(), any(), any());

        final String record = envelopeJson(eventId, CHALLENGE_COMPLETED, payload(), PRODUCER, 1, TIMESTAMP);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .hasMessageContaining("Database error");

        verify(acknowledgment, never()).acknowledge();

        reset(challengeClosureService);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService).processClosure(UUID.fromString(eventId), TOPIC,
                closure(ORGANIZATION_ID, CLOSED_AT, CHALLENGE_COMPLETED));
        verify(acknowledgment).acknowledge();
    }

    @ParameterizedTest
    @ValueSource(strings = {"id_user", "challenge_id", "id_course"})
    @DisplayName("Sin un campo obligatorio del payload va a la DLT y no confirma offset")
    void missingPayloadFieldThrows(final String field) throws Exception {
        final Map<String, Object> body = payload();
        body.remove(field);
        final String record = envelopeJson(CHALLENGE_COMPLETED, body);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(field);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @ParameterizedTest
    @ValueSource(strings = {"id_user", "challenge_id", "id_course"})
    @DisplayName("Con un campo del payload malformado va a la DLT y no confirma offset")
    void malformedPayloadFieldThrows(final String field) throws Exception {
        final Map<String, Object> body = payload();
        body.put(field, "invalid-uuid");
        final String record = envelopeJson(CHALLENGE_COMPLETED, body);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(field);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Timestamp nulo o en blanco lanza IllegalArgumentException")
    void missingTimestampThrows() throws Exception {
        final String record = envelopeJson(UUID.randomUUID().toString(), CHALLENGE_COMPLETED, payload(),
                PRODUCER, 1, "   ");

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("timestamp");

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-a-timestamp", "2026-10-21T18:00:00ZZ", "2026-10-21T18:00:00+03:00junk", "2026-10-21 18:00:00Z"})
    @DisplayName("Timestamp malformado lanza IllegalArgumentException")
    void malformedTimestampThrows(final String invalidTimestamp) throws Exception {
        final String record = envelopeJson(UUID.randomUUID().toString(), CHALLENGE_COMPLETED, payload(),
                PRODUCER, 1, invalidTimestamp);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("timestamp");

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Envelope sin event_id o en blanco se descarta y confirma")
    void missingEventIdIsDiscarded() throws Exception {
        final String record = envelopeJson(null, CHALLENGE_COMPLETED, payload(), PRODUCER, 1, TIMESTAMP);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Envelope con event_id no UUID lanza IllegalArgumentException")
    void malformedEventIdThrows() throws Exception {
        final String record = envelopeJson("invalid-uuid", CHALLENGE_COMPLETED, payload(), PRODUCER, 1, TIMESTAMP);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("event_id");

        verify(challengeClosureService, never()).processClosure(any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("JSON malformado lanza IllegalArgumentException")
    void malformedJsonThrows() {
        assertThatThrownBy(() -> consumer.handle("invalid-json{", TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Failed to parse envelope");

        verify(acknowledgment, never()).acknowledge();
    }
}
