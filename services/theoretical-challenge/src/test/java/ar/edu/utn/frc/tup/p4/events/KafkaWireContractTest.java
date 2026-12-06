package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Issue #84: contratos-kafka v8, un solo nombre en el wire. */
class KafkaWireContractTest {

    private static final Instant WHEN = Instant.parse("2026-10-11T21:00:00Z");
    private static final UUID EVENT = UUID.randomUUID();
    private static final UUID ATTEMPT = UUID.randomUUID();
    private final JsonMapper mapper = JsonMapper.builder().build();
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-10-20T12:00:00Z"), ZoneOffset.UTC);
    private final EvaluationService evaluations = mock(EvaluationService.class);
    private final ProcessedEventRepository processed = mock(ProcessedEventRepository.class);
    private final DraftAttemptRepository drafts = mock(DraftAttemptRepository.class);
    private final AttemptExpiredHandler handler = new AttemptExpiredHandler(mapper, new PlatformEventProperties(),
            evaluations, processed, drafts,
            new EventOrganizationCheck(),
            FIXED_CLOCK);

    @BeforeEach
    void attemptsBelongToPrimaryTestOrganization() {
        // HU112: the handler reads the organization of the local attempt before anything else.
        when(drafts.findOrganizationIdByDeliveryId(any())).thenReturn(Optional.of(TestOrganizations.PRIMARY));
    }

    @Test
    @DisplayName("#84: los tres eventos publicados tienen seis campos snake_case y version 1")
    void publishesEveryPayloadWithExactKeys() {
        assertPayload("CHALLENGE_CORRECTED", new ChallengeCorrectedPayload("attempt", BigDecimal.ONE, "COMPLETED"),
                "attempt_id", "quality", "status");
        assertPayload("ATTEMPT_FINALIZED", new AttemptFinalizedPayload("attempt", WHEN), "attempt_id", "submitted_at");
        // HU54 (contrato G04-Motor v0.4 §5.2): todos los campos van, ninguno es opcional.
        assertPayload("CHALLENGE_GRADE_RECTIFIED", new GradeRectifiedPayload("attempt", 2, new BigDecimal("60.00"),
                        new BigDecimal("80.50"), "audit", "motivo", "professor", WHEN),
                "attempt_id", "grade_revision", "previous_quality", "quality", "audit_id", "reason",
                "performed_by_user_id", "rectified_at");
        assertPayload("THEORETICAL_CONTENT_PERSISTED", new TheoreticalContentPersistedPayload("challenge", "content"),
                "challenge_id", "content_id");
        assertThat(mapper.valueToTree(new AttemptFinalizedPayload("attempt", WHEN)).propertyNames())
                .containsExactlyInAnyOrder("attempt_id", "submitted_at");
        assertThat(mapper.valueToTree(new RecalculationRequired(1L, 2L, 3L, "professor", null, WHEN)).propertyNames())
                .contains("itemId", "previousVersionId", "newVersionId", "authorId", "requestedAt");
    }

    @Test
    @DisplayName("#84: las variables libres del mail conservan los marcadores de la plantilla")
    void preservesTemplateVariables() {
        final Map<String, Object> variables = Map.of("firstNames", "Ana", "enlace", "https://example.org", "vence_en_horas", 2);
        final JsonNode envelope = publish("EMAIL_2FA", Map.of("variables", variables));
        assertThat(envelope.path("payload").path("variables")).isEqualTo(mapper.valueToTree(variables));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ATTEMPT_EXPIRED", "CHALLENGE_ABORTED"})
    @DisplayName("#84: los vencimientos en snake_case se aplican y se deduplican")
    void consumesCanonicalEvents(final String type) {
        when(evaluations.expire(eq(ATTEMPT), any(), any())).thenReturn(true);
        when(evaluations.expireCorrectionByEngine(ATTEMPT)).thenReturn(true);
        assertThat(handler.handle(envelope(type))).isTrue();
        verify(processed).saveAndFlush(any());
        when(processed.existsById(new ProcessedEventEntity.Key(TestOrganizations.PRIMARY, EVENT))).thenReturn(true);
        assertThat(handler.handle(envelope(type))).isFalse();
    }

    @Test
    @DisplayName("#84: ignora eventos de vencimiento que no publicó el Motor")
    void rejectsEventsFromUnexpectedProducers() {
        final String message = envelope("ATTEMPT_EXPIRED").replace(
                "tema-03-challenges-service", "another-service");

        assertThat(handler.handle(message)).isFalse();
        verifyNoInteractions(evaluations, processed);
    }

    @Test
    @DisplayName("#84 / HU112: an unscoped Motor fixture is rejected and accepted when it asserts an organization")
    void rejectsUnscopedMotorAttemptExpiredFixtureAndConsumesItWhenScoped() throws Exception {
        final String fixture = new ClassPathResource("events/motor-attempt-expired.json")
                .getContentAsString(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> handler.handle(fixture))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event organization_id is required");
        final String message = withOrganization(fixture);
        final UUID motorEvent = UUID.fromString("11111111-1111-1111-1111-111111111111");
        final UUID motorAttempt = UUID.fromString("22222222-2222-2222-2222-222222222222");
        when(evaluations.expire(eq(motorAttempt), any(), any())).thenReturn(true);

        assertThat(handler.handle(message)).isTrue();
        verify(evaluations).expire(eq(motorAttempt), any(), any());
        verify(processed).saveAndFlush(argThat(event ->
                event.getEventId().equals(motorEvent) && event.getEventType().equals("ATTEMPT_EXPIRED")));
    }

    @Test
    @DisplayName("#84 / HU112: an unscoped Motor fixture is rejected and accepted when it asserts an organization")
    void rejectsUnscopedMotorChallengeAbortedFixtureAndConsumesItWhenScoped() throws Exception {
        final String fixture = new ClassPathResource("events/motor-challenge-aborted.json")
                .getContentAsString(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> handler.handle(fixture))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event organization_id is required");
        final String message = withOrganization(fixture);
        final UUID motorAttempt = UUID.fromString("22222222-2222-2222-2222-222222222222");
        when(evaluations.expireCorrectionByEngine(motorAttempt)).thenReturn(true);

        assertThat(handler.handle(message)).isTrue();
        verify(evaluations).expireCorrectionByEngine(motorAttempt);
        verify(processed).saveAndFlush(argThat(event ->
                event.getEventType().equals("CHALLENGE_ABORTED")));
    }

    @ParameterizedTest
    @CsvSource({"event_type,eventType", "event_version,eventVersion",
            "content_type,contentType", "closure_reason,closureReason"})
    @DisplayName("#84: no se leen alias camelCase del sobre ni del payload")
    void discardsCamelCaseFields(final String canonical, final String oldName) {
        assertThat(handler.handle(envelope("CHALLENGE_ABORTED").replace(canonical, oldName))).isFalse();
        verifyNoInteractions(evaluations, processed);
    }

    @ParameterizedTest
    @CsvSource({"event_id,eventId", "id_attempt,attemptId"})
    @DisplayName("#84: un vencimiento propio con su id en camelCase no se lee y va a la DLT sin reintentos")
    void deadLettersARelevantEventWithCamelCaseIds(final String canonical, final String oldName) {
        assertThatThrownBy(() -> handler.handle(envelope("CHALLENGE_ABORTED").replace(canonical, oldName)))
                .isInstanceOf(InvalidEventException.class);
        verifyNoInteractions(evaluations, processed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "0", "2", "1.5", "\"1\"", "4294967297"})
    @DisplayName("#84: event_version debe ser el entero 1")
    void discardsUnsupportedVersions(final String version) {
        assertThat(handler.handle(envelope("CHALLENGE_ABORTED").replace("\"event_version\": 1", "\"event_version\": " + version)))
                .isFalse();
        verifyNoInteractions(evaluations, processed);
    }

    @Test
    @DisplayName("#84: una version omitida y un sobre camelCase completo no se procesan")
    void discardsMissingVersionAndLegacyEnvelope() {
        final String canonical = envelope("ATTEMPT_EXPIRED");
        assertThat(handler.handle(canonical.replace("\"event_version\": 1,", ""))).isFalse();
        assertThat(handler.handle(canonical.replace("event_id", "eventId").replace("event_type", "eventType")
                .replace("event_version", "eventVersion").replace("id_attempt", "attemptId"))).isFalse();
        verifyNoInteractions(evaluations, processed);
    }

    private void assertPayload(final String type, final Object payload, final String... keys) {
        assertThat(publish(type, payload).path("payload").propertyNames()).containsExactlyInAnyOrder(keys);
    }

    private JsonNode publish(final String type, final Object payload) {
        final OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        final OutboxEventWriter writer = new OutboxEventWriter(repository, mapper, new PlatformEventProperties());
        final OutboxEventEntity row = writer.write(new OutboxEventWriter.PendingEvent(TestOrganizations.PRIMARY, type,
                "EVALUATION", "id", "key", payload, WHEN));
        final JsonNode envelope = mapper.readTree(row.getPayload());
        assertThat(envelope.propertyNames())
                .containsExactlyInAnyOrder("event_id", "event_type", "event_version", "timestamp", "producer",
                        "organization_id", "payload");
        // HU112: the organization of the aggregate, from its row; event_version stays 1 (additive field).
        assertThat(envelope.path("organization_id").asText()).isEqualTo(TestOrganizations.PRIMARY.toString());
        assertThat(envelope.path("event_id").asText()).isEqualTo(row.getEventId().toString());
        assertThat(envelope.path("event_type").asText()).isEqualTo(type);
        assertThat(envelope.path("event_version").asInt()).isEqualTo(1);
        return envelope;
    }

    private static String envelope(final String type) {
        return """
                {"event_id": "%s", "organization_id": "%s", "event_type": "%s", "event_version": 1,
                 "timestamp": "2026-10-11T21:00:00Z", "producer": "tema-03-challenges-service",
                 "payload": {"id_attempt": "%s", "content_type": "THEORETICAL",
                             "result": {"closure_reason": "EXPIRED"}}}
                """.formatted(EVENT, TestOrganizations.PRIMARY, type, ATTEMPT);
    }

    private static String withOrganization(final String event) {
        return event.replaceFirst("[{]", "{\"organization_id\": \"" + TestOrganizations.PRIMARY + "\", ");
    }
}
