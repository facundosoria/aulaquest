package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditActorNameLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.LlmCredentialAuditEventParser;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjectionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.LlmCredentialAuditProjector;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit tests for {@link LlmCredentialAuditIngestionHandler}. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class LlmCredentialAuditIngestionHandlerTest {

    private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ORG_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CREDENTIAL_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID USER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Mock
    private KafkaOrganizationResolver organizationResolver;

    @Mock
    private AuditActorNameLookup actorNameLookup;

    @Mock
    private LlmCredentialAuditProjector projector;

    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    @Mock
    private IngestionRecorder ingestionRecorder;

    @Mock
    private TransactionTemplate transactionTemplate;

    private LlmCredentialAuditIngestionHandler handler;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        LlmCredentialAuditEventParser parser = new LlmCredentialAuditEventParser(objectMapper);
        handler = new LlmCredentialAuditIngestionHandler(objectMapper, parser, organizationResolver,
                actorNameLookup, projector, deadLetterPublisher, ingestionRecorder, transactionTemplate);
    }

    @Test
    @DisplayName("Unrelated llm.events messages return false so score ingestion handles them")
    void handleIfCredentialAudit_scoreEvent_returnsFalse() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, "attempt-1",
                "{\"event_type\":\"SCORE_CALCULATED\",\"event_id\":\"" + EVENT_ID + "\"}");

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertFalse(handled);
        verify(projector, never()).project(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Valid credential audit event resolves actor name and projects entry")
    void handleIfCredentialAudit_validEvent_projectsAndRecordsOutcome() {
        // GIVEN
        stubTransactionTemplate();
        String json = validRotationJson();
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, CREDENTIAL_ID.toString(), json);
        when(organizationResolver.resolve(any(), eq(record))).thenReturn(ORG_ID);
        when(projector.alreadyProjected(ORG_ID, EVENT_ID.toString())).thenReturn(false);
        when(actorNameLookup.namesOf(List.of(USER_ID.toString()), ORG_ID))
                .thenReturn(Map.of(USER_ID.toString(), "Grace Hopper"));
        when(projector.project(any(), eq(EVENT_ID.toString()), eq(ORG_ID), eq("Grace Hopper")))
                .thenReturn(CourseAuditProjectionOutcome.RECORDED);

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertTrue(handled);
        verify(projector).project(any(), eq(EVENT_ID.toString()), eq(ORG_ID), eq("Grace Hopper"));
        verify(ingestionRecorder).record(eq(LlmEventConsumer.SOURCE_TEAM), eq("llm.events"),
                any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("Invalid credential audit payload is dead-lettered and returns true")
    void handleIfCredentialAudit_invalidPayload_deadLettersAndReturnsTrue() {
        // GIVEN
        stubTransactionTemplate();
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_CREATED",
                  "organization_id": "%s",
                  "payload": { "entity": { "type": "PROVIDER_CREDENTIAL" } }
                }
                """.formatted(EVENT_ID, ORG_ID);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, CREDENTIAL_ID.toString(), json);

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertTrue(handled);
        verify(deadLetterPublisher).publish(eq("llm.events"), eq(CREDENTIAL_ID.toString()), eq(json), any());
        verify(ingestionRecorder).recordFailure(any(IngestionFailureReport.class));
        verify(projector, never()).project(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A record without a value is not a credential event and is left to score ingestion")
    void handleIfCredentialAudit_nullValue_returnsFalse() {
        // GIVEN
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, "attempt-1", null);

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertFalse(handled);
        verifyNoInteractions(organizationResolver, projector, deadLetterPublisher, ingestionRecorder);
    }

    @Test
    @DisplayName("An envelope that cannot be decoded after the parse is dead-lettered instead of failing")
    void handleIfCredentialAudit_unreadableEnvelope_deadLettersAndReturnsTrue() {
        // GIVEN
        stubTransactionTemplate();
        String json = validRotationJson().replace("\"event_type\"", "\"event_version\": \"abc\", \"event_type\"");
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, CREDENTIAL_ID.toString(), json);

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertTrue(handled);
        verify(deadLetterPublisher).publish(eq("llm.events"), eq(CREDENTIAL_ID.toString()), eq(json), any());
        verify(ingestionRecorder).recordFailure(any(IngestionFailureReport.class));
        verifyNoInteractions(organizationResolver, projector);
    }

    @Test
    @DisplayName("An organization that does not match the trusted context is dead-lettered")
    void handleIfCredentialAudit_organizationMismatch_deadLettersAndReturnsTrue() {
        // GIVEN
        stubTransactionTemplate();
        String json = validRotationJson();
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, CREDENTIAL_ID.toString(), json);
        when(organizationResolver.resolve(any(), eq(record))).thenThrow(new IllegalArgumentException("mismatch"));

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertTrue(handled);
        verify(deadLetterPublisher).publish(eq("llm.events"), eq(CREDENTIAL_ID.toString()), eq(json), any());
        verify(ingestionRecorder).recordFailure(any(IngestionFailureReport.class));
        verify(projector, never()).project(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A redelivered event is counted as a duplicate")
    void handleIfCredentialAudit_duplicateProjection_recordsDuplicate() {
        // GIVEN
        stubTransactionTemplate();
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>("llm.events", 0, 0L, CREDENTIAL_ID.toString(), validRotationJson());
        when(organizationResolver.resolve(any(), eq(record))).thenReturn(ORG_ID);
        when(projector.project(any(), eq(EVENT_ID.toString()), eq(ORG_ID), any()))
                .thenReturn(CourseAuditProjectionOutcome.DUPLICATE);

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertTrue(handled);
        verify(ingestionRecorder).record(eq(LlmEventConsumer.SOURCE_TEAM), eq("llm.events"),
                any(), eq(IngestionOutcome.DUPLICATE));
    }

    @Test
    @DisplayName("With the kill switch off nothing is written and nothing is counted as processed")
    void handleIfCredentialAudit_disabledProjection_doesNotRecordIngestion() {
        // GIVEN
        stubTransactionTemplate();
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>("llm.events", 0, 0L, CREDENTIAL_ID.toString(), validRotationJson());
        when(organizationResolver.resolve(any(), eq(record))).thenReturn(ORG_ID);
        when(projector.project(any(), eq(EVENT_ID.toString()), eq(ORG_ID), any()))
                .thenReturn(CourseAuditProjectionOutcome.DISABLED);

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertTrue(handled);
        verifyNoInteractions(ingestionRecorder, deadLetterPublisher);
    }

    @Test
    @DisplayName("A failing directory lookup does not stop the audit entry, which goes without a name")
    void handleIfCredentialAudit_actorLookupFails_projectsWithoutName() {
        // GIVEN
        stubTransactionTemplate();
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>("llm.events", 0, 0L, CREDENTIAL_ID.toString(), validRotationJson());
        when(organizationResolver.resolve(any(), eq(record))).thenReturn(ORG_ID);
        when(actorNameLookup.namesOf(List.of(USER_ID.toString()), ORG_ID))
                .thenThrow(new IllegalStateException("directory down"));
        when(projector.project(any(), eq(EVENT_ID.toString()), eq(ORG_ID), isNull()))
                .thenReturn(CourseAuditProjectionOutcome.RECORDED);

        // WHEN
        boolean handled = handler.handleIfCredentialAudit(record);

        // THEN
        assertTrue(handled);
        verify(projector).project(any(), eq(EVENT_ID.toString()), eq(ORG_ID), isNull());
        verify(ingestionRecorder).record(eq(LlmEventConsumer.SOURCE_TEAM), eq("llm.events"),
                any(), eq(IngestionOutcome.PROCESSED));
    }

    @SuppressWarnings("unchecked")
    private void stubTransactionTemplate() {
        doAnswer(invocation -> {
            Consumer<TransactionStatus> action = invocation.getArgument(0);
            action.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
    }

    private static String validRotationJson() {
        return """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_SECRET_ROTATED",
                  "organization_id": "%s",
                  "payload": {
                    "credential_id": "%s",
                    "occurred_at": "2026-11-20T12:10:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": { "type": "PROVIDER_CREDENTIAL", "display_name": "Prod Key", "provider_key": "openai", "scope": "GLOBAL" }
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, CREDENTIAL_ID, USER_ID);
    }
}
