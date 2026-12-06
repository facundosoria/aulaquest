package ar.edu.utn.frc.tup.p4.llm.score;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmScoreEventParserTest {
    private static final String ID = "ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581";
    private static final String ATTEMPT = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String ORGANIZATION = "00000000-0000-4000-8000-000000000001";
    private static final String TRACE = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private final ObjectMapper mapper = new ObjectMapper();
    private final LlmScoreEventParser parser = new LlmScoreEventParser(mapper);

    @ParameterizedTest
    @ValueSource(strings = {"SCORE_CALCULATED", "SCORE_DEFERRED", "SCORE_NOT_EVALUATED",
            "SCORE_DEFERRED_RETRY_EXHAUSTED", "SCORE_UNDER_REVIEW"})
    void recognizesOnlyTheOwnedResults(String type) {
        ObjectNode event = envelope(type);
        assertThat(parser.parse(record(event, type))).get().satisfies(parsed -> {
            assertThat(parsed.type()).isEqualTo(type);
            assertThat(parsed.attemptId()).isEqualTo(UUID.fromString(ATTEMPT));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"ATTEMPT_CLOSED", "EVALUATOR_UNAVAILABLE", "EVALUATOR_RECOVERED", "SCORE_CORRECTED"})
    void ignoresUnownedEventsWithoutInterpretingTheirPayload(String type) {
        assertThat(parser.parse(new LlmScoreRecord(null, null, null, null, null, null,
                mapper.createObjectNode().put("event_type", type).toString()))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "2", "1.5", "\"1\"", "null", "4294967297"})
    void rejectsUnsupportedAndOverflowingVersions(String version) throws Exception {
        ObjectNode event = envelope("SCORE_CALCULATED");
        event.set("event_version", mapper.readTree(version));
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .hasMessage("event_version must be 1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"timestamp", "course_cohort_id", "learner_id", "event_id"})
    void rejectsInvalidTimestampAndIdentities(String field) {
        ObjectNode event = envelope("SCORE_CALCULATED");
        ObjectNode target = field.equals("course_cohort_id") || field.equals("learner_id")
                ? (ObjectNode) event.path("payload") : event;
        target.put(field, "invalid");
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "null", "invalid", ""})
    void rejectsBodiesWithoutAValidObjectAndEventType(String body) {
        assertThatThrownBy(() -> parser.parse(new LlmScoreRecord(null, null, null, null, null, null, body)))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @Test
    void enforcesEnvelopeFieldsProducerPayloadAndCanonicalUtcText() {
        ObjectNode event = envelope("SCORE_CALCULATED");
        event.put("extra", "field");
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .hasMessage("event envelope must contain exactly the six contract fields, "
                        + "optionally with organization_id");
        event.remove("extra");
        event.put("producer", "foreign-service");
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .hasMessage("producer must be tema-07-llm-service");
        event.put("producer", "tema-07-llm-service").put("timestamp", "2026-10-09T12:00:00+00:00");
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .hasMessage("timestamp must be an ISO-8601 UTC instant");
        event.put("timestamp", "invalidZ");
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .hasMessage("timestamp must be an ISO-8601 UTC instant");
        event.put("timestamp", "2026-10-09T12:00:00Z").putNull("payload");
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .hasMessage("payload must be an object");
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventId", "eventType", "traceparent", "requestId"})
    void rejectsMismatchedOrMissingKafkaHeaders(String field) {
        ObjectNode event = envelope("SCORE_CALCULATED");
        LlmScoreRecord record = new LlmScoreRecord(ATTEMPT,
                field.equals("eventId") ? null : ID, field.equals("eventType") ? null : "SCORE_CALCULATED",
                field.equals("traceparent") ? null : TRACE, field.equals("requestId") ? null : "request", null, event.toString());
        assertThatThrownBy(() -> parser.parse(record)).isInstanceOf(InvalidLlmEventException.class);
    }

    @Test
    void acceptsTheSixFieldEnvelopeWithoutOrganization() {
        assertThat(parser.parse(record(envelope("SCORE_CALCULATED"), "SCORE_CALCULATED")))
                .get().satisfies(parsed -> assertThat(parsed.organizationId()).isNull());
    }

    @Test
    void acceptsOrganizationAfterThePayloadWithMatchingHeader() {
        ObjectNode event = envelope("SCORE_CALCULATED").put("organization_id", ORGANIZATION);
        assertThat(parser.parse(record(event, "SCORE_CALCULATED", ORGANIZATION)))
                .get().satisfies(parsed -> assertThat(parsed.organizationId())
                        .isEqualTo(UUID.fromString(ORGANIZATION)));
        assertThat(parser.parse(record(event, "SCORE_CALCULATED"))).isPresent();
    }

    @Test
    void acceptsOrganizationHeaderWithoutBodyField() {
        assertThat(parser.parse(record(envelope("SCORE_CALCULATED"), "SCORE_CALCULATED", ORGANIZATION)))
                .get().satisfies(parsed -> assertThat(parsed.organizationId())
                        .isEqualTo(UUID.fromString(ORGANIZATION)));
    }

    @Test
    void comparesOrganizationHeaderAndBodyAsUuidsIgnoringCase() {
        ObjectNode event = envelope("SCORE_CALCULATED")
                .put("organization_id", "0000000A-0000-4000-8000-00000000000B".toLowerCase());
        assertThat(parser.parse(record(event, "SCORE_CALCULATED", "0000000A-0000-4000-8000-00000000000B")))
                .isPresent();
    }

    @Test
    void rejectsOrganizationThatIsNotAUuid() {
        ObjectNode event = envelope("SCORE_CALCULATED").put("organization_id", "not-a-uuid");
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class);
        assertThatThrownBy(() -> parser.parse(record(envelope("SCORE_CALCULATED"), "SCORE_CALCULATED", "bad")))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @Test
    void rejectsOrganizationHeaderThatDiffersFromTheEnvelope() {
        ObjectNode event = envelope("SCORE_CALCULATED").put("organization_id", ORGANIZATION);
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED",
                "00000000-0000-4000-8000-000000000002")))
                .hasMessage("organization_id header must match the envelope");
    }

    @Test
    void stillRejectsUnknownFieldsNextToOrganization() {
        ObjectNode event = envelope("SCORE_CALCULATED").put("organization_id", ORGANIZATION).put("extra", "x");
        assertThatThrownBy(() -> parser.parse(record(event, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessageContaining("six contract fields");
    }

    private ObjectNode envelope(String type) {
        ObjectNode event = mapper.createObjectNode().put("event_id", ID).put("event_type", type)
                .put("event_version", 1).put("timestamp", "2026-10-09T12:00:00Z").put("producer", "tema-07-llm-service");
        event.putObject("payload").put("attempt_id", ATTEMPT)
                .put("course_cohort_id", "0d4680bb-8249-4c33-b468-307b55bd0031")
                .put("learner_id", "b5d151f1-9f08-45fd-b067-3bb163021b10");
        return event;
    }

    private LlmScoreRecord record(ObjectNode event, String type) {
        return record(event, type, null);
    }

    private LlmScoreRecord record(ObjectNode event, String type, String organizationHeader) {
        return new LlmScoreRecord(ATTEMPT, ID, type, TRACE, "request", organizationHeader, event.toString());
    }
}
