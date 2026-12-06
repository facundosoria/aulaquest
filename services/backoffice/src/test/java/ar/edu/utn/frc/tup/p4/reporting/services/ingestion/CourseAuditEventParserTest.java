package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

/** Unit tests for the five course governance wire contracts. */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("CourseAuditEventParser")
class CourseAuditEventParserTest {

    /** Fixture reader, kept outside the injected parser dependency. */
    private static final ObjectMapper READER = new ObjectMapper();

    /** Cohort identifier shared by the wire examples. */
    private static final UUID COHORT = UUID.fromString("abcdef12-3456-4789-abcd-0123456789ab");

    /** Event identifier shared by the wire examples. */
    private static final UUID EVENT = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Owning organization in the envelope. */
    private static final UUID ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Course base reported by Courses. */
    private static final UUID BASE = UUID.fromString("33333333-3333-4333-8333-333333333333");

    /** Reported actor identifier. */
    private static final String ACTOR = "44444444-4444-4444-8444-444444444444";

    /** Assigned or unassigned professor identifier. */
    private static final String PROFESSOR = "55555555-5555-4555-8555-555555555555";

    /** Envelope timestamp takes precedence over payload instants. */
    private static final Instant TIMESTAMP = Instant.parse("2026-10-08T12:00:00Z");

    /** Injected codec, isolated from the parser under test. */
    @Mock
    private ObjectMapper objectMapper;

    /** Parser with no Spring context or external services. */
    @InjectMocks
    private CourseAuditEventParser parser;

    /** Checks activation metadata and its exact diff. */
    @Test
    @DisplayName("Activation preserves envelope identity and the reported schedule")
    void parse_activated_returnsTypedEvent() throws IOException {
        // GIVEN
        String json = fixture("cohort-activated");
        // WHEN
        CourseAuditEvent event = parsed(json);
        // THEN
        assertEquals(EVENT, event.getEventId());
        assertEquals("COURSE_COHORT_ACTIVATED", event.getEventType());
        assertEquals(TIMESTAMP, event.getOccurredAt());
        assertEquals(ORGANIZATION, event.getOrganizationId());
        assertEquals(COHORT, event.getCohortId());
        assertEquals(BASE, event.getCourseBaseId());
        assertNull(event.getActorId());
        assertNull(event.getCorrelationId());
        assertEquals("COH-ABCDEF12", event.getEntityKey());
        assertNull(event.getOldValue());
        assertEquals(Map.of("status", "ACTIVE", "start_date", "2026-10-01", "end_date", "2026-12-01"),
                event.getNewValue());
        assertNull(event.getProfessorId());
        assertNull(event.getProfessorRole());
        assertNull(event.getAiEnabled());
    }

    /** Checks the diff of each remaining real payload shape. */
    @ParameterizedTest
    @CsvSource({"cohort-archived,COURSE_COHORT_ARCHIVED", "professor-assigned,PROFESSOR_ASSIGNED",
            "professor-unassigned,PROFESSOR_UNASSIGNED", "ai-toggled,COURSE_COHORT_AI_TOGGLED"})
    @DisplayName("Real course payloads produce only the reported old or new values")
    void parse_realShape_returnsExactDiff(String name, String type) throws IOException {
        // GIVEN
        String json = fixture(name);
        // WHEN
        CourseAuditEvent event = parsed(json);
        // THEN
        assertEquals(type, event.getEventType());
        assertEquals(COHORT, event.getCohortId());
        assertEquals(TIMESTAMP, event.getOccurredAt());
        switch (type) {
            case "COURSE_COHORT_ARCHIVED" -> {
                assertEquals(ACTOR, event.getActorId());
                assertEquals(Map.of("status", "ARCHIVED"), event.getNewValue());
                assertNull(event.getOldValue());
            }
            case "PROFESSOR_ASSIGNED" -> {
                assertEquals(ACTOR, event.getActorId());
                assertEquals(PROFESSOR, event.getProfessorId());
                assertEquals("GESTOR", event.getProfessorRole());
                assertEquals(Map.of("professor_id", PROFESSOR, "role", "GESTOR"), event.getNewValue());
                assertNull(event.getOldValue());
            }
            case "PROFESSOR_UNASSIGNED" -> {
                assertNull(event.getActorId());
                assertEquals(PROFESSOR, event.getProfessorId());
                assertNull(event.getProfessorRole());
                assertEquals(Map.of("professor_id", PROFESSOR), event.getOldValue());
                assertNull(event.getNewValue());
            }
            default -> {
                assertNull(event.getActorId());
                assertNull(event.getCourseBaseId());
                assertEquals(Boolean.TRUE, event.getAiEnabled());
                assertEquals(Map.of("ai_enabled", true), event.getNewValue());
                assertNull(event.getOldValue());
            }
        }
    }

    /** Checks legacy aliases on both envelope and payload. */
    @Test
    @DisplayName("Legacy camelCase fields map to the same typed event")
    void parse_legacyCamelCase_returnsTypedEvent() throws IOException {
        // GIVEN
        String json = fixture("professor-assigned-legacy");
        // WHEN
        CourseAuditEvent event = parsed(json);
        // THEN
        assertEquals(EVENT, event.getEventId());
        assertEquals(ORGANIZATION, event.getOrganizationId());
        assertEquals(BASE, event.getCourseBaseId());
        assertEquals(ACTOR, event.getActorId());
        assertEquals(PROFESSOR, event.getProfessorId());
        assertEquals("PROFESSOR", event.getProfessorRole());
        assertEquals("request-123", event.getCorrelationId());
    }

    /** Checks actor precedence and the producer's two fallback fields. */
    @ParameterizedTest
    @CsvSource({"professor-assigned,assigned_by_user_id,present", "professor-unassigned,unassigned_by_user_id,present",
            "professor-assigned,assigned_by_user_id,null", "professor-unassigned,unassigned_by_user_id,null",
            "professor-assigned,assigned_by_user_id,missing", "professor-unassigned,unassigned_by_user_id,missing"})
    @DisplayName("An explicit actor wins; an absent or null actor uses the event-specific author")
    void parse_actorPrecedence_usesReportedActor(String name, String fallback, String state) throws IOException {
        // GIVEN
        ObjectNode envelope = envelope(name);
        ObjectNode payload = (ObjectNode) envelope.get("payload");
        payload.put(fallback, PROFESSOR);
        if ("present".equals(state)) {
            payload.put("actor_id", ACTOR);
        } else if ("null".equals(state)) {
            payload.putNull("actor_id");
        } else {
            payload.remove("actor_id");
        }
        // WHEN
        CourseAuditEvent event = parsed(envelope.toString());
        // THEN
        assertEquals("present".equals(state) ? ACTOR : PROFESSOR, event.getActorId());
    }

    /** Checks missing, null, blank and malformed required identifiers. */
    @ParameterizedTest
    @ValueSource(strings = {"event_id", "organization_id", "payload.course_cohort_id"})
    @DisplayName("Required identifiers reject missing, null, blank, non-text and noncanonical UUID values")
    void parse_badRequiredIdentifier_returnsInvalid(String path) throws IOException {
        // GIVEN
        String[] invalidValues = {null, "null", "\"\"", "\"  \"", "12", "{}", "\"invalid\"", "\"1-1-1-1-1\""};
        for (String value : invalidValues) {
            ObjectNode root = envelope("cohort-activated");
            ObjectNode parent = path.startsWith("payload.") ? (ObjectNode) root.get("payload") : root;
            String field = path.substring(path.lastIndexOf('.') + 1);
            if (value == null) {
                parent.remove(field);
            } else {
                parent.set(field, READER.readTree(value));
            }
            // WHEN
            CourseAuditParseResult result = parse(root.toString());
            // THEN
            assertInvalid(result);
            assertTrue(result.getReason().contains(field));
        }
    }

    /** Checks optional UUIDs without silently discarding malformed actors. */
    @ParameterizedTest
    @ValueSource(strings = {"actor_id", "assigned_by_user_id", "course_base_id", "professor_id"})
    @DisplayName("Present optional identifiers must be canonical UUID strings")
    void parse_badOptionalIdentifier_returnsInvalid(String field) throws IOException {
        // GIVEN
        ObjectNode root = envelope("professor-assigned");
        ObjectNode payload = (ObjectNode) root.get("payload");
        payload.remove("actor_id");
        payload.put(field, "not-a-uuid");
        // WHEN
        CourseAuditParseResult result = parse(root.toString());
        // THEN
        assertInvalid(result);
        assertTrue(result.getReason().contains(field));
    }

    /** Checks that an invalid explicit actor never falls back to another id. */
    @ParameterizedTest
    @ValueSource(strings = {"\"\"", "\"  \"", "42", "false", "{}", "[]", "\"not-a-uuid\""})
    @DisplayName("A malformed explicit actor is invalid even with a valid fallback")
    void parse_invalidPreferredActor_returnsInvalid(String actor) throws IOException {
        // GIVEN
        ObjectNode root = envelope("professor-assigned");
        ((ObjectNode) root.get("payload")).set("actor_id", READER.readTree(actor));
        // WHEN
        CourseAuditParseResult result = parse(root.toString());
        // THEN
        assertInvalid(result);
        assertFalse(result.getReason().contains("not-a-uuid"));
    }

    /** Checks unsupported events before examining their payload. */
    @ParameterizedTest
    @ValueSource(strings = {"STUDENT_ENROLLED", "COURSE_PARAMETERS_CHANGED", "UNKNOWN", "course_cohort_activated"})
    @DisplayName("Out-of-scope events are unsupported, not malformed")
    void parse_unknownType_returnsUnsupported(String type) throws IOException {
        // GIVEN
        String json = "{\"event_type\":\"" + type + "\",\"payload\":null}";
        // WHEN
        CourseAuditParseResult result = parse(json);
        // THEN
        assertEquals(CourseAuditParseResult.Outcome.UNSUPPORTED, result.getOutcome());
        assertNull(result.getEvent());
        assertNull(result.getReason());
    }

    /** Checks invalid envelopes and checked JSON decoding errors. */
    @ParameterizedTest
    @ValueSource(strings = {"malformed-json", "missing-cohort", "invalid-actor", "invalid-ai"})
    @DisplayName("Malformed fixture variants return invalid without throwing")
    void parse_malformedFixture_returnsInvalid(String name) throws IOException {
        // GIVEN
        String json = fixture(name);
        // WHEN
        CourseAuditParseResult result = parse(json);
        // THEN
        assertInvalid(result);
    }

    /** Checks absent JSON input without invoking the codec. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("Null and blank input is invalid")
    void parse_absentInput_returnsInvalid(String json) {
        // GIVEN
        // WHEN
        CourseAuditParseResult result = parser.parse(json);
        // THEN
        assertInvalid(result);
    }

    /** Checks envelope and payload structure and the event discriminator. */
    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "42", "{}", "{\"event_type\":null}",
            "{\"event_type\":42}", "{\"event_type\":\" \"}"})
    @DisplayName("Non-object envelopes and absent or invalid event types are invalid")
    void parse_badEnvelope_returnsInvalid(String json) throws IOException {
        // GIVEN
        // WHEN
        CourseAuditParseResult result = parse(json);
        // THEN
        assertInvalid(result);
    }

    /** Checks payload structures after the supported-type gate. */
    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "42", "\"text\""})
    @DisplayName("Supported events require an object payload")
    void parse_badPayload_returnsInvalid(String payload) throws IOException {
        // GIVEN
        ObjectNode root = envelope("cohort-activated");
        root.set("payload", READER.readTree(payload));
        // WHEN
        CourseAuditParseResult result = parse(root.toString());
        // THEN
        assertInvalid(result);
    }

    /** Checks the distinction between a missing and JSON-null payload. */
    @Test
    @DisplayName("A supported event cannot omit its payload")
    void parse_missingPayload_returnsInvalid() throws IOException {
        // GIVEN
        ObjectNode root = envelope("cohort-activated");
        root.remove("payload");
        // WHEN
        CourseAuditParseResult result = parse(root.toString());
        // THEN
        assertInvalid(result);
        assertEquals("payload must be an object", result.getReason());
    }

    /** Checks false is not treated as an absent flag. */
    @Test
    @DisplayName("AI disabled is preserved as false without inferring the previous flag")
    void parse_aiDisabled_preservesFalse() throws IOException {
        // GIVEN
        ObjectNode root = envelope("ai-toggled");
        ((ObjectNode) root.get("payload")).put("ai_enabled", false);
        // WHEN
        CourseAuditEvent event = parsed(root.toString());
        // THEN
        assertEquals(Boolean.FALSE, event.getAiEnabled());
        assertEquals(Map.of("ai_enabled", false), event.getNewValue());
        assertNull(event.getOldValue());
    }

    /** Checks absent and malformed type-specific values. */
    @ParameterizedTest
    @CsvSource({"ai-toggled,ai_enabled", "professor-assigned,professor_id", "professor-assigned,role",
            "professor-unassigned,professor_id"})
    @DisplayName("Type-specific required values cannot be missing or null")
    void parse_missingTypeSpecificField_returnsInvalid(String name, String field) throws IOException {
        // GIVEN
        ObjectNode root = envelope(name);
        ((ObjectNode) root.get("payload")).remove(field);
        // WHEN
        CourseAuditParseResult result = parse(root.toString());
        // THEN
        assertInvalid(result);
    }

    /** Checks timestamp fallback without clock access. */
    @ParameterizedTest
    @CsvSource({"cohort-archived,archived_at", "professor-assigned,assigned_at",
            "professor-unassigned,unassigned_at", "ai-toggled,changed_at"})
    @DisplayName("A missing envelope timestamp uses the reported payload instant")
    void parse_missingTimestamp_usesPayloadInstant(String name, String field) throws IOException {
        // GIVEN
        ObjectNode root = envelope(name);
        root.remove("timestamp");
        String reported = root.get("payload").get(field).asText();
        // WHEN
        CourseAuditEvent event = parsed(root.toString());
        // THEN
        assertEquals(Instant.parse(reported), event.getOccurredAt());
    }

    /** Checks that missing facts remain null rather than becoming guesses. */
    @Test
    @DisplayName("Unreported dates, base and actor remain null")
    void parse_optionalFactsAbsent_doesNotInventValues() throws IOException {
        // GIVEN
        ObjectNode root = envelope("cohort-activated");
        root.remove("timestamp");
        ObjectNode payload = (ObjectNode) root.get("payload");
        payload.remove("course_base_id");
        payload.remove("actor_id");
        payload.remove("start_date");
        payload.putNull("end_date");
        // WHEN
        CourseAuditEvent event = parsed(root.toString());
        // THEN
        assertNull(event.getOccurredAt());
        assertNull(event.getCourseBaseId());
        assertNull(event.getActorId());
        assertTrue(event.getNewValue().containsKey("start_date"));
        assertNull(event.getNewValue().get("start_date"));
        assertNull(event.getNewValue().get("end_date"));
    }

    /** Checks invalid timestamp input without exposing its value. */
    @ParameterizedTest
    @ValueSource(strings = {"\"not-an-instant\"", "\"\"", "42", "{}"})
    @DisplayName("Malformed reported timestamps are invalid")
    void parse_badTimestamp_returnsInvalid(String timestamp) throws IOException {
        // GIVEN
        ObjectNode root = envelope("cohort-activated");
        root.set("timestamp", READER.readTree(timestamp));
        // WHEN
        CourseAuditParseResult result = parse(root.toString());
        // THEN
        assertInvalid(result);
        assertTrue(result.getReason().contains("timestamp"));
    }

    /** Checks stable keys for both alphabetic and zero-leading UUIDs. */
    @ParameterizedTest
    @CsvSource({"abcdef12-3456-4789-abcd-0123456789ab,COH-ABCDEF12",
            "00000001-0000-4000-8000-000000000000,COH-00000001"})
    @DisplayName("Entity keys use exactly the first eight uppercase hexadecimal digits")
    void buildEntityKey_validUuid_returnsShortStableCode(String id, String expected) {
        // GIVEN
        UUID cohortId = UUID.fromString(id);
        // WHEN
        String key = CourseAuditEventParser.buildEntityKey(cohortId);
        // THEN
        assertEquals(expected, key);
    }

    /** Checks the explicit precondition of the public key helper. */
    @Test
    @DisplayName("The entity key builder requires a cohort identifier")
    void buildEntityKey_nullUuid_throwsNullPointerException() {
        // GIVEN
        // WHEN
        NullPointerException exception = assertThrows(NullPointerException.class,
                () -> CourseAuditEventParser.buildEntityKey(null));
        // THEN
        assertEquals("cohortId is required", exception.getMessage());
    }

    /** Checks immutable diff snapshots before the later projector sees them. */
    @Test
    @DisplayName("Parser diffs cannot be mutated by downstream code")
    void parse_validEvent_returnsUnmodifiableDiff() throws IOException {
        // GIVEN
        CourseAuditEvent event = parsed(fixture("cohort-activated"));
        // WHEN
        // THEN
        assertThrows(UnsupportedOperationException.class, () -> event.getNewValue().put("status", "OTHER"));
    }

    /** Tree parsing must avoid another JSON decode.
     * @param fixtureName supported wire fixture
     * @throws IOException if the fixture cannot be loaded
     */
    @ParameterizedTest
    @ValueSource(strings = {"cohort-activated", "cohort-archived", "professor-assigned",
            "professor-unassigned", "ai-toggled", "professor-assigned-legacy"})
    @DisplayName("A decoded envelope is parsed without using the JSON codec")
    void parse_decodedEnvelope_returnsFactsWithoutDecoding(String fixtureName) throws IOException {
        // GIVEN
        ObjectNode root = envelope(fixtureName);
        ObjectNode original = root.deepCopy();
        // WHEN
        CourseAuditParseResult result = parser.parse(root);
        // THEN
        assertEquals(CourseAuditParseResult.Outcome.PARSED, result.getOutcome());
        assertEquals(COHORT, result.getEvent().getCohortId());
        assertEquals(original, root);
        verifyNoInteractions(objectMapper);
    }

    /** Invalid tree structures are rejected without JSON decoding.
     * @param json absent or non-object JSON
     * @throws IOException if the fixture cannot be decoded
     */
    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "true", "{}"})
    @DisplayName("Invalid decoded envelope structures return a safe failure")
    void parse_invalidTree_returnsInvalid(String json) throws IOException {
        // GIVEN
        JsonNode root = READER.readTree(json);
        // WHEN
        CourseAuditParseResult result = parser.parse(root);
        // THEN
        assertInvalid(result);
        verifyNoInteractions(objectMapper);
    }

    /** A missing decoded tree follows the same invalid-result contract. */
    @Test
    @DisplayName("A null decoded envelope returns a safe failure")
    void parse_nullTree_returnsInvalid() {
        // GIVEN
        JsonNode root = null;
        // WHEN
        CourseAuditParseResult result = parser.parse(root);
        // THEN
        assertInvalid(result);
        verifyNoInteractions(objectMapper);
    }

    /** Long or NUL-tainted correlation ids are normalized to column limits. */
    @Test
    @DisplayName("Correlation ids strip NUL characters and truncate to 100 chars")
    void parse_longOrNulCorrelationId_normalizesToBounds() throws IOException {
        // GIVEN
        ObjectNode root = envelope("cohort-activated");
        root.put("correlation_id", "  " + "\u0000" + "a".repeat(120) + "  ");
        ObjectNode onlyNul = envelope("cohort-activated");
        onlyNul.put("correlation_id", "\u0000\u0000   ");
        // WHEN
        CourseAuditEvent bounded = parsed(root.toString());
        CourseAuditEvent cleared = parsed(onlyNul.toString());
        // THEN
        assertEquals("a".repeat(100), bounded.getCorrelationId());
        assertNull(cleared.getCorrelationId());
    }

    /** Reads fixture JSON and asserts a successful parse. */
    private CourseAuditEvent parsed(String json) throws IOException {
        CourseAuditParseResult result = parse(json);
        assertEquals(CourseAuditParseResult.Outcome.PARSED, result.getOutcome(), result.getReason());
        assertNull(result.getReason());
        assertNotNull(result.getEvent());
        return result.getEvent();
    }

    /** Delegates only JSON decoding to the fixture codec through a mock. */
    private CourseAuditParseResult parse(String json) throws IOException {
        when(objectMapper.readTree(anyString())).thenAnswer(invocation -> READER.readTree((String) invocation.getArgument(0)));
        return parser.parse(json);
    }

    /** Reads a fixture as an editable envelope. */
    private ObjectNode envelope(String name) throws IOException {
        return (ObjectNode) READER.readTree(fixture(name));
    }

    /** Reads one UTF-8 wire example from the test classpath. */
    private String fixture(String name) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream("/events/courses/" + name + ".json")) {
            assertNotNull(stream, name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Checks the invalid-result invariant and safe diagnostic. */
    private void assertInvalid(CourseAuditParseResult result) {
        assertEquals(CourseAuditParseResult.Outcome.INVALID, result.getOutcome());
        assertNull(result.getEvent());
        assertNotNull(result.getReason());
        assertFalse(result.getReason().isBlank());
    }
}
