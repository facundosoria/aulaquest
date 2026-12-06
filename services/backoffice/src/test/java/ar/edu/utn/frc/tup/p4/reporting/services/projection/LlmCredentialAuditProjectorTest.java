package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSourceLookup;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSources;
import ar.edu.utn.frc.tup.p4.reporting.configs.LlmCredentialAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.LlmCredentialAuditEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for {@link LlmCredentialAuditProjector}. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class LlmCredentialAuditProjectorTest {

    private static final UUID ORG_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String EVENT_ID = "11111111-1111-1111-1111-111111111111";

    @Mock
    private ProcessedEventRegistry registry;

    @Mock
    private AuditSourceLookup sourceLookup;

    @Mock
    private AuditRecorder recorder;

    private LlmCredentialAuditProperties properties;
    private LlmCredentialAuditProjector projector;

    @BeforeEach
    void setUp() {
        properties = new LlmCredentialAuditProperties();
        projector = new LlmCredentialAuditProjector(registry, sourceLookup, recorder, properties);
    }

    @Test
    @DisplayName("Disabled kill switch skips projection without touching registry or recorder")
    void project_disabled_returnsDisabled() {
        // GIVEN
        properties.setEnabled(false);

        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(sampleEvent(), EVENT_ID, ORG_ID, "Ada Lovelace");

        // THEN
        assertEquals(CourseAuditProjectionOutcome.DISABLED, outcome);
        verify(registry, never()).shouldProcess(any(), any(), any(), any(), any());
        verify(recorder, never()).record(any());
    }

    @Test
    @DisplayName("Duplicate event in processed registry is skipped")
    void project_duplicateInRegistry_returnsDuplicate() {
        // GIVEN
        when(registry.shouldProcess(ORG_ID, EVENT_ID, AuditActions.PROVIDER_CREDENTIAL_CREATED,
                LlmCredentialAuditProjector.TOPIC, LlmCredentialAuditProjector.CONSUMER)).thenReturn(false);

        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(sampleEvent(), EVENT_ID, ORG_ID, "Ada Lovelace");

        // THEN
        assertEquals(CourseAuditProjectionOutcome.DUPLICATE, outcome);
        verify(recorder, never()).record(any());
    }

    @Test
    @DisplayName("Duplicate event in audit_entry source lookup is skipped")
    void project_duplicateInAuditSource_returnsDuplicate() {
        // GIVEN
        when(registry.shouldProcess(ORG_ID, EVENT_ID, AuditActions.PROVIDER_CREDENTIAL_CREATED,
                LlmCredentialAuditProjector.TOPIC, LlmCredentialAuditProjector.CONSUMER)).thenReturn(true);
        when(sourceLookup.existsBySourceAndSourceEventId(AuditSources.LLM_SERVICE, EVENT_ID)).thenReturn(true);

        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(sampleEvent(), EVENT_ID, ORG_ID, "Ada Lovelace");

        // THEN
        assertEquals(CourseAuditProjectionOutcome.DUPLICATE, outcome);
        verify(recorder, never()).record(any());
    }

    @Test
    @DisplayName("Valid credential event records LLM_CREDENTIAL entry with sanitized actor name")
    void project_validEvent_recordsAuditEntry() {
        // GIVEN
        when(registry.shouldProcess(ORG_ID, EVENT_ID, AuditActions.PROVIDER_CREDENTIAL_CREATED,
                LlmCredentialAuditProjector.TOPIC, LlmCredentialAuditProjector.CONSUMER)).thenReturn(true);
        when(sourceLookup.existsBySourceAndSourceEventId(AuditSources.LLM_SERVICE, EVENT_ID)).thenReturn(false);

        // WHEN
        CourseAuditProjectionOutcome outcome = projector.project(sampleEvent(), EVENT_ID, ORG_ID, "Ada\u0000 Lovelace");

        // THEN
        assertEquals(CourseAuditProjectionOutcome.RECORDED, outcome);
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(recorder).record(captor.capture());
        AuditRecord record = captor.getValue();
        assertEquals(AuditEntityTypes.LLM_CREDENTIAL, record.getEntityType());
        assertEquals(AuditSources.LLM_SERVICE, record.getSource());
        assertEquals(EVENT_ID, record.getSourceEventId());
        assertEquals("Ada Lovelace", record.getActorName());
        assertEquals("openai/Prod Key", record.getEntityKey());
    }

    @Test
    @DisplayName("alreadyProjected returns false when event is unseen and enabled")
    void alreadyProjected_unseenEvent_returnsFalse() {
        // GIVEN
        when(registry.isProcessed(ORG_ID, EVENT_ID, LlmCredentialAuditProjector.CONSUMER)).thenReturn(false);
        when(sourceLookup.existsBySourceAndSourceEventId(AuditSources.LLM_SERVICE, EVENT_ID)).thenReturn(false);

        // WHEN
        boolean projected = projector.alreadyProjected(ORG_ID, EVENT_ID);

        // THEN
        assertFalse(projected);
    }

    @Test
    @DisplayName("alreadyProjected returns true when event is already in processed registry")
    void alreadyProjected_seenInRegistry_returnsTrue() {
        // GIVEN
        when(registry.isProcessed(ORG_ID, EVENT_ID, LlmCredentialAuditProjector.CONSUMER)).thenReturn(true);

        // WHEN
        boolean projected = projector.alreadyProjected(ORG_ID, EVENT_ID);

        // THEN
        assertTrue(projected);
    }

    private static LlmCredentialAuditEvent sampleEvent() {
        return LlmCredentialAuditEvent.builder()
                .eventId(UUID.fromString(EVENT_ID))
                .eventType(AuditActions.PROVIDER_CREDENTIAL_CREATED)
                .organizationId(ORG_ID)
                .occurredAt(Instant.parse("2026-11-20T12:00:00Z"))
                .credentialId(UUID.fromString("33333333-3333-3333-3333-333333333333"))
                .actorId("44444444-4444-4444-4444-444444444444")
                .actorKind(AuditActorKind.PERSON)
                .entityKey("openai/Prod Key")
                .entityLabel("Prod Key")
                .newValue(Map.of("status", "ACTIVE"))
                .build();
    }
}
