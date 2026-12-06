package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditProperties;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit tests for AdministrativeAuditPublisherImpl (S2 2.3).
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class AdministrativeAuditPublisherImplTest {

    private static final String BLANK_MESSAGE = "The audit event %s must not be blank";

    @Mock
    private DomainEventOutbox domainEventOutbox;

    /** Shared snapshot policy, isolated from publisher routing tests. */
    @Mock
    private AuditSnapshotSanitizer sanitizer;

    private AdministrativeAuditPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        lenient().when(sanitizer.sanitizeMap(anyMap(), anyString(), nullable(String.class)))
                .thenAnswer(call -> call.getArgument(0));
        publisher = new AdministrativeAuditPublisherImpl(domainEventOutbox, auditTopic("identity.audit.events"), sanitizer);
    }

    private static AuditProperties auditTopic(String topic) {
        AuditProperties properties = new AuditProperties();
        properties.setTopic(topic);
        return properties;
    }

    @AfterEach
    void clearReadOnlyFlag() {
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    private static AdministrativeAuditEventDto validEvent() {
        return AdministrativeAuditEventDto.builder()
                .action("LLM_PROVIDER_CREDENTIAL_CREATED")
                .target("LLM_PROVIDER_CREDENTIAL")
                .targetKey("cred-42")
                .newValue(Map.of("provider", "anthropic", "status", "ACTIVE"))
                .actorId("usr-admin-1")
                .actorRole("ADMIN")
                .build();
    }

    private OutboxEventRequestDto capturedRequest() {
        ArgumentCaptor<OutboxEventRequestDto> captor = ArgumentCaptor.forClass(OutboxEventRequestDto.class);
        verify(domainEventOutbox).append(captor.capture());
        return captor.getValue();
    }

    private AdministrativeAuditEventDto capturedPayload() {
        return (AdministrativeAuditEventDto) capturedRequest().getPayload();
    }

    private void assertRejected(AdministrativeAuditEventDto event, String expectedMessage) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> publisher.publish(event));
        assertEquals(expectedMessage, ex.getMessage());
        verifyNoInteractions(domainEventOutbox);
    }

    @Test
    @DisplayName("publish appends the audit event to the outbox field by field")
    void publish_withValidEvent_appendsRequestFieldByField() {
        // GIVEN
        AdministrativeAuditEventDto event = validEvent();

        // WHEN
        publisher.publish(event);

        // THEN
        OutboxEventRequestDto request = capturedRequest();
        assertEquals("LLM_PROVIDER_CREDENTIAL", request.getAggregateType());
        assertEquals("cred-42", request.getAggregateId());
        assertEquals("usr-admin-1", request.getPartitionKey());
        assertEquals("LLM_PROVIDER_CREDENTIAL_CREATED", request.getEventType());
        assertEquals("identity.audit.events", request.getTopic());
        AdministrativeAuditEventDto payload = (AdministrativeAuditEventDto) request.getPayload();
        assertEquals("LLM_PROVIDER_CREDENTIAL_CREATED", payload.getAction());
        assertEquals("LLM_PROVIDER_CREDENTIAL", payload.getTarget());
        assertEquals("cred-42", payload.getTargetKey());
        assertNull(payload.getOldValue());
        assertEquals(Map.of("provider", "anthropic", "status", "ACTIVE"), payload.getNewValue());
        assertEquals("usr-admin-1", payload.getActorId());
        assertEquals("ADMIN", payload.getActorRole());
    }

    @Test
    @DisplayName("publish routes to the configured audit topic")
    void publish_withConfiguredTopic_usesIt() {
        // GIVEN
        AdministrativeAuditPublisherImpl configured =
                new AdministrativeAuditPublisherImpl(domainEventOutbox, auditTopic("identity.audit.events.v2"), sanitizer);

        // WHEN
        configured.publish(validEvent());

        // THEN
        assertEquals("identity.audit.events.v2", capturedRequest().getTopic());
    }

    @ParameterizedTest(name = "configured topic \"{0}\" falls back to identity.audit.events")
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("publish never lets a blank topic send the audit to administration.events")
    void publish_withBlankConfiguredTopic_usesDefaultTopic(String configuredTopic) {
        // GIVEN
        AdministrativeAuditPublisherImpl configured =
                new AdministrativeAuditPublisherImpl(domainEventOutbox, auditTopic(configuredTopic), sanitizer);

        // WHEN
        configured.publish(validEvent());

        // THEN
        assertEquals(AuditProperties.DEFAULT_TOPIC, capturedRequest().getTopic());
    }

    @Test
    @DisplayName("publish rejects a null event without touching the outbox")
    void publish_withNullEvent_throwsIllegalArgumentException() {
        // WHEN / THEN
        assertRejected(null, "The audit event must not be null");
    }

    static Stream<Arguments> missingMandatoryFields() {
        Consumer<AdministrativeAuditEventDto> noAction = e -> e.setAction(null);
        Consumer<AdministrativeAuditEventDto> blankAction = e -> e.setAction("  ");
        Consumer<AdministrativeAuditEventDto> noTarget = e -> e.setTarget(null);
        Consumer<AdministrativeAuditEventDto> blankTarget = e -> e.setTarget("");
        Consumer<AdministrativeAuditEventDto> noTargetKey = e -> e.setTargetKey(null);
        Consumer<AdministrativeAuditEventDto> blankTargetKey = e -> e.setTargetKey(" ");
        Consumer<AdministrativeAuditEventDto> noActor = e -> e.setActorId(null);
        Consumer<AdministrativeAuditEventDto> blankActor = e -> e.setActorId("");
        Consumer<AdministrativeAuditEventDto> noRole = e -> e.setActorRole(null);
        Consumer<AdministrativeAuditEventDto> blankRole = e -> e.setActorRole(" ");
        return Stream.of(
                Arguments.of("action null", noAction, "action"),
                Arguments.of("action blank", blankAction, "action"),
                Arguments.of("target null", noTarget, "target"),
                Arguments.of("target blank", blankTarget, "target"),
                Arguments.of("targetKey null", noTargetKey, "targetKey"),
                Arguments.of("targetKey blank", blankTargetKey, "targetKey"),
                Arguments.of("actorId null", noActor, "actorId"),
                Arguments.of("actorId blank", blankActor, "actorId"),
                Arguments.of("actorRole null", noRole, "actorRole"),
                Arguments.of("actorRole blank", blankRole, "actorRole"));
    }

    @ParameterizedTest(name = "{0} is rejected naming {2}")
    @MethodSource("missingMandatoryFields")
    @DisplayName("publish rejects an event without a mandatory field and names that field")
    void publish_withMissingMandatoryField_throwsNamingTheField(
            String scenario, Consumer<AdministrativeAuditEventDto> breakEvent, String field) {
        // GIVEN
        AdministrativeAuditEventDto event = validEvent();
        breakEvent.accept(event);

        // WHEN / THEN
        assertRejected(event, String.format(BLANK_MESSAGE, field));
    }

    @ParameterizedTest(name = "action \"{0}\" is accepted")
    @ValueSource(strings = {"A", "A_1", "LLM2_MODEL", "LLM_MODEL_ACTIVATED"})
    @DisplayName("publish accepts well-formed SCREAMING_SNAKE_CASE actions, boundaries included")
    void publish_withWellFormedAction_appendsTheEvent(String action) {
        // GIVEN
        AdministrativeAuditEventDto event = validEvent();
        event.setAction(action);

        // WHEN
        publisher.publish(event);

        // THEN
        assertEquals(action, capturedRequest().getEventType());
    }

    @ParameterizedTest(name = "action \"{0}\" is rejected")
    @ValueSource(strings = {"llm_model_activated", "LlmModelActivated", "1_MODEL_ACTIVATED", "LLM MODEL",
            "LLM-MODEL", "LLM_", "LLM__MODEL", "_LLM"})
    @DisplayName("publish rejects an action that is not SCREAMING_SNAKE_CASE")
    void publish_withMalformedAction_throwsIllegalArgumentException(String action) {
        // GIVEN
        AdministrativeAuditEventDto event = validEvent();
        event.setAction(action);

        // WHEN / THEN
        assertRejected(event, "The audit action must be in SCREAMING_SNAKE_CASE");
    }

    @ParameterizedTest(name = "role {0} is accepted")
    @ValueSource(strings = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT", "MS"})
    @DisplayName("publish accepts every role of the API Gateway contract v3")
    void publish_withGatewayRole_appendsTheEvent(String role) {
        // GIVEN
        AdministrativeAuditEventDto event = validEvent();
        event.setActorRole(role);

        // WHEN
        publisher.publish(event);

        // THEN
        assertEquals(role, capturedPayload().getActorRole());
    }

    @ParameterizedTest(name = "role {0} is rejected")
    @ValueSource(strings = {"AUDITOR", "PROFESOR", "ALUMNO", "admin", "ROLE_ADMIN"})
    @DisplayName("publish rejects a role outside the API Gateway contract v3")
    void publish_withUnknownRole_throwsIllegalArgumentException(String role) {
        // GIVEN
        AdministrativeAuditEventDto event = validEvent();
        event.setActorRole(role);

        // WHEN / THEN
        assertRejected(event, "The audit actorRole must be one of ADMIN, GESTOR, PROFESSOR, STUDENT or MS");
    }

    @Test
    @DisplayName("publish rejects a read-only transaction, where the outbox row would be lost")
    void publish_insideReadOnlyTransaction_throwsIllegalStateException() {
        // GIVEN
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        AdministrativeAuditEventDto event = validEvent();

        // WHEN
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> publisher.publish(event));

        // THEN
        assertEquals("The audit event cannot be written inside a read-only transaction", ex.getMessage());
        verifyNoInteractions(domainEventOutbox);
    }

    @Test
    @DisplayName("publish keeps a null newValue null instead of snapshotting it")
    void publish_withNullNewValue_keepsItNull() {
        // GIVEN an event that only carries the old value
        AdministrativeAuditEventDto event = AdministrativeAuditEventDto.builder()
                .action("LLM_PROVIDER_CREDENTIAL_DISABLED")
                .target("LLM_PROVIDER_CREDENTIAL")
                .targetKey("cred-7")
                .oldValue(Map.of("status", "ACTIVE"))
                .actorId("usr-admin-1")
                .actorRole("ADMIN")
                .build();

        // WHEN
        publisher.publish(event);

        // THEN the new value stays null
        assertNull(capturedPayload().getNewValue());
        assertEquals(Map.of("status", "ACTIVE"), capturedPayload().getOldValue());
    }

    @Test
    @DisplayName("publish delegates both snapshots to the shared sanitizer")
    void publish_sensitiveSnapshots_usesSharedPolicy() {
        // GIVEN
        Map<String, Object> snapshot = Map.of("api_key", "hidden");
        Map<String, Object> masked = Map.of("api_key", AuditSnapshotSanitizer.MASK);
        when(sanitizer.sanitizeMap(snapshot, "oldValue", "cred-42")).thenReturn(masked);
        when(sanitizer.sanitizeMap(snapshot, "newValue", "cred-42")).thenReturn(masked);
        AdministrativeAuditEventDto event = validEvent();
        event.setOldValue(snapshot);
        event.setNewValue(snapshot);
        // WHEN
        publisher.publish(event);
        // THEN
        AdministrativeAuditEventDto payload = capturedPayload();
        assertEquals(masked, payload.getOldValue());
        assertEquals(masked, payload.getNewValue());
        assertEquals(AuditSnapshotSanitizer.MASK, AdministrativeAuditPublisherImpl.MASK);
        verify(sanitizer).sanitizeMap(snapshot, "oldValue", "cred-42");
        verify(sanitizer).sanitizeMap(snapshot, "newValue", "cred-42");
    }
}
