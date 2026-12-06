package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for {@link LlmCredentialAuditEventParser}. */
@Tag("unit")
class LlmCredentialAuditEventParserTest {

    private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ORG_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CREDENTIAL_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID USER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID COURSE_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID MOVEMENT_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");

    private final LlmCredentialAuditEventParser parser = new LlmCredentialAuditEventParser(new ObjectMapper());

    @Test
    @DisplayName("Unrelated event types on llm.events are reported as unsupported")
    void parse_scoreCalculated_returnsUnsupported() {
        // GIVEN
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "SCORE_CALCULATED",
                  "organization_id": "%s",
                  "payload": {}
                }
                """.formatted(EVENT_ID, ORG_ID);

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.UNSUPPORTED, result.getOutcome());
    }

    @Test
    @DisplayName("Personal scope credentials are ignored as unsupported")
    void parse_personalScope_returnsUnsupported() {
        // GIVEN
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_CREATED",
                  "organization_id": "%s",
                  "payload": {
                    "credential_id": "%s",
                    "occurred_at": "2026-11-20T12:00:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": { "type": "PROVIDER_CREDENTIAL", "display_name": "My Key", "provider_key": "openai", "scope": "PERSONAL" }
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, CREDENTIAL_ID, USER_ID);

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.UNSUPPORTED, result.getOutcome());
    }

    @Test
    @DisplayName("Created event extracts key, label, course scope, and active status")
    void parse_createdCourseCredential_returnsParsedEvent() {
        // GIVEN
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_CREATED",
                  "organization_id": "%s",
                  "correlation_id": "req-123",
                  "payload": {
                    "schema_version": 1,
                    "credential_id": "%s",
                    "occurred_at": "2026-11-20T12:00:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": {
                      "type": "PROVIDER_CREDENTIAL",
                      "display_name": "Course Key",
                      "provider_key": "openai",
                      "scope": "COURSE",
                      "course_cohort_id": "%s"
                    }
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, CREDENTIAL_ID, USER_ID, COURSE_ID);

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.PARSED, result.getOutcome());
        LlmCredentialAuditEvent event = result.getEvent();
        assertEquals(AuditActions.PROVIDER_CREDENTIAL_CREATED, event.getEventType());
        assertEquals("credential/33333333", event.getEntityKey());
        assertEquals("Course Key", event.getEntityLabel());
        assertEquals(COURSE_ID, event.getCourseId());
        assertEquals(AuditActorKind.PERSON, event.getActorKind());
        assertEquals(USER_ID.toString(), event.getActorId());
        assertEquals("ACTIVE", event.getNewValue().get("status"));
        assertNull(event.getOldValue());
    }

    @Test
    @DisplayName("Updated event captures display name diff and configuration key names without values")
    void parse_updatedEvent_extractsNameDiffAndConfigKeysOnly() {
        // GIVEN
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_UPDATED",
                  "organization_id": "%s",
                  "payload": {
                    "credential_id": "%s",
                    "occurred_at": "2026-11-20T12:05:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": { "type": "PROVIDER_CREDENTIAL", "display_name": "New Name", "provider_key": "anthropic", "scope": "GLOBAL" },
                    "changes": {
                      "display_name": { "before": "Old Name", "after": "New Name" },
                      "configuration_keys": ["base_url", "timeout_ms"]
                    }
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, CREDENTIAL_ID, USER_ID);

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.PARSED, result.getOutcome());
        LlmCredentialAuditEvent event = result.getEvent();
        assertEquals("Old Name", event.getOldValue().get("display_name"));
        assertEquals("New Name", event.getNewValue().get("display_name"));
        assertEquals(List.of("base_url", "timeout_ms"), event.getNewValue().get("configuration_keys_changed"));
    }

    @Test
    @DisplayName("Secret rotation records rotated marker without secret material")
    void parse_secretRotated_recordsMinimalSafeSnapshot() {
        // GIVEN
        String json = """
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

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.PARSED, result.getOutcome());
        LlmCredentialAuditEvent event = result.getEvent();
        assertTrue(Boolean.TRUE.equals(event.getNewValue().get("rotated")));
        assertEquals(CREDENTIAL_ID.toString(), event.getNewValue().get("credential_id"));
        assertNull(event.getOldValue());
    }

    @Test
    @DisplayName("Disabled event records transition from ACTIVE to DISABLED")
    void parse_disabledEvent_recordsStatusTransition() {
        // GIVEN
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_DISABLED",
                  "organization_id": "%s",
                  "payload": {
                    "credential_id": "%s",
                    "occurred_at": "2026-11-20T12:15:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": { "type": "PROVIDER_CREDENTIAL", "display_name": "Old Key", "provider_key": "openai", "scope": "GLOBAL" }
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, CREDENTIAL_ID, USER_ID);

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.PARSED, result.getOutcome());
        LlmCredentialAuditEvent event = result.getEvent();
        assertEquals("ACTIVE", event.getOldValue().get("status"));
        assertEquals("DISABLED", event.getNewValue().get("status"));
    }

    @Test
    @DisplayName("Funds movement events extract movement details and reason")
    void parse_fundsToppedUp_extractsMovementAndReason() {
        // GIVEN
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_FUNDS_TOPPED_UP",
                  "organization_id": "%s",
                  "payload": {
                    "credential_id": "%s",
                    "occurred_at": "2026-11-20T12:20:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": { "type": "PROVIDER_CREDENTIAL", "display_name": "Prod Key", "provider_key": "openai", "scope": "GLOBAL" },
                    "funds": {
                      "movement_id": "%s",
                      "movement": "TOP_UP",
                      "amount_usd": "25.00",
                      "funded_usd_after": "100.00"
                    },
                    "reason": "Monthly budget top-up"
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, CREDENTIAL_ID, USER_ID, MOVEMENT_ID);

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.PARSED, result.getOutcome());
        LlmCredentialAuditEvent event = result.getEvent();
        assertEquals("TOP_UP", event.getNewValue().get("movement"));
        assertEquals("25.00", event.getNewValue().get("amount_usd"));
        assertEquals("100.00", event.getNewValue().get("funded_usd_after"));
        assertEquals("Monthly budget top-up", event.getReason());
    }

    @Test
    @DisplayName("Missing required credential_id returns invalid result")
    void parse_missingCredentialId_returnsInvalid() {
        // GIVEN
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_CREATED",
                  "organization_id": "%s",
                  "payload": {
                    "occurred_at": "2026-11-20T12:00:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": { "type": "PROVIDER_CREDENTIAL", "display_name": "Key", "provider_key": "openai", "scope": "GLOBAL" }
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, USER_ID);

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.INVALID, result.getOutcome());
    }

    @Test
    @DisplayName("A credential event without scope is invalid, so a personal key cannot slip into the audit")
    void parse_missingScope_returnsInvalid() {
        // GIVEN
        String json = createdJson("");

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.INVALID, result.getOutcome());
        assertEquals("scope is required", result.getReason());
    }

    @Test
    @DisplayName("A scope that is neither organization nor personal is invalid and does not echo its value")
    void parse_unknownScope_returnsInvalid() {
        // GIVEN
        String json = createdJson(", \"scope\": \"INDIVIDUAL\"");

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.INVALID, result.getOutcome());
        assertEquals("entity.scope is not supported", result.getReason());
    }

    @Test
    @DisplayName("The USER scope alias is ignored like PERSONAL")
    void parse_userScopeAlias_returnsUnsupported() {
        // GIVEN
        String json = createdJson(", \"scope\": \"user\"");

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.UNSUPPORTED, result.getOutcome());
    }

    @Test
    @DisplayName("The STUDENT scope is ignored like PERSONAL and USER")
    void parse_studentScope_returnsUnsupported() {
        // GIVEN
        String json = createdJson(", \"scope\": \"STUDENT\"");

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.UNSUPPORTED, result.getOutcome());
    }

    @Test
    @DisplayName("Updated event without display name or configuration key changes keeps null snapshots and stable key")
    void parse_updatedEventWithoutVisibleChanges_keepsNullSnapshotsAndStableKey() {
        // GIVEN
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_UPDATED",
                  "organization_id": "%s",
                  "payload": {
                    "credential_id": "%s",
                    "occurred_at": "2026-11-20T12:05:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": { "type": "PROVIDER_CREDENTIAL", "display_name": "Prod Key", "provider_key": "openai", "scope": "GLOBAL" },
                    "changes": {}
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, CREDENTIAL_ID, USER_ID);

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.PARSED, result.getOutcome());
        LlmCredentialAuditEvent event = result.getEvent();
        assertEquals("credential/33333333", event.getEntityKey());
        assertEquals("Prod Key", event.getEntityLabel());
        assertNull(event.getOldValue());
        assertNull(event.getNewValue());
    }

    @Test
    @DisplayName("Organization scopes are accepted whatever their case")
    void parse_globalScopeLowerCase_returnsParsedEvent() {
        // GIVEN
        String json = createdJson(", \"scope\": \"global\"");

        // WHEN
        LlmCredentialAuditParseResult result = parser.parse(json);

        // THEN
        assertEquals(LlmCredentialAuditParseResult.Outcome.PARSED, result.getOutcome());
        assertEquals("GLOBAL", result.getEvent().getNewValue().get("scope"));
    }

    private static String createdJson(String scopeFragment) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "PROVIDER_CREDENTIAL_CREATED",
                  "organization_id": "%s",
                  "payload": {
                    "credential_id": "%s",
                    "occurred_at": "2026-11-20T12:00:00Z",
                    "actor": { "user_id": "%s", "kind": "PERSON" },
                    "entity": { "type": "PROVIDER_CREDENTIAL", "display_name": "Key", "provider_key": "openai"%s }
                  }
                }
                """.formatted(EVENT_ID, ORG_ID, CREDENTIAL_ID, USER_ID, scopeFragment);
    }
}
