package ar.edu.utn.frc.tup.p4.llm.score;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.llm.outbox.AttemptClosedOutboxService.AttemptClosedPayload;
import ar.edu.utn.frc.tup.p4.llm.outbox.AttemptClosedOutboxService.TranscriptTurn;
import ar.edu.utn.frc.tup.p4.llm.outbox.LlmEventEnvelope;
import ar.edu.utn.frc.tup.p4.llm.outbox.TutorEvaluationSnapshot;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The wire of the llm-service exchange on {@code llm.events}, in both directions, after the move
 * to {@code contratos-kafka} version 8 (snake_case, no camelCase alias). The outgoing
 * {@code ATTEMPT_CLOSED} is serialized the way the outbox does it and every key of it is checked;
 * the incoming {@code SCORE_*} events go through the real parser and validator, and their
 * camelCase twins must be rejected. The Kafka header names are a separate decision (tpi-llm#150).
 */
class LlmWireContractTest {

    private static final Pattern SNAKE_CASE = Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*");
    private static final String ORGANIZATION = "9c4e2557-86bd-4a89-9676-24e581a9605b";
    private static final String EVENT_ID = "ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581";
    private static final String ATTEMPT = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String COHORT = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String LEARNER = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String TRACE = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    /** The very factory of the ObjectMapper bean the outbox service and the score parser are given. */
    private final ObjectMapper mapper = new MappersConfig().objectMapper();
    private final LlmScoreEventParser parser = new LlmScoreEventParser(mapper);
    private final LlmScorePayloadValidator validator = new LlmScorePayloadValidator();

    @Test
    void theLegacyAttemptClosedLeavesInSnakeCaseAtAnyDepth() throws Exception {
        AttemptClosedPayload payload = new AttemptClosedPayload(ATTEMPT, "challenge-1", COHORT, LEARNER,
                List.of(new TranscriptTurn("student", "How do I start?"),
                        new TranscriptTurn("tutor", "Read the test.")));

        JsonNode event = mapper.readTree(json(payload));

        assertEnvelope(event);
        assertThat(keys(event.get("payload"))).containsExactlyInAnyOrder(
                "attempt_id", "challenge_id", "course_cohort_id", "learner_id", "transcript");
        assertThat(nonSnakeCaseKeys(event)).isEmpty();
    }

    @Test
    void theLegacyAttemptClosedOmitsTheChallengeWhenItIsUnknown() throws Exception {
        AttemptClosedPayload payload = new AttemptClosedPayload(ATTEMPT, null, COHORT, LEARNER, List.of());

        JsonNode event = mapper.readTree(json(payload));

        assertThat(keys(event.get("payload"))).containsExactlyInAnyOrder(
                "attempt_id", "course_cohort_id", "learner_id", "transcript");
    }

    @Test
    void theEnrichedSnapshotLeavesInSnakeCaseAtAnyDepth() throws Exception {
        TutorEvaluationSnapshot snapshot = new TutorEvaluationSnapshot(ATTEMPT, "challenge-1", COHORT, LEARNER,
                "conversation-1", List.of(new TutorEvaluationSnapshot.Turn(UUID.fromString(EVENT_ID), 1,
                        "tutor", "Read the test.", Instant.parse("2026-10-09T12:00:00Z"), "RESPONDED", null, null, null)));

        JsonNode event = mapper.readTree(json(snapshot));

        assertEnvelope(event);
        assertThat(keys(event.get("payload"))).containsExactlyInAnyOrder(
                "attempt_id", "challenge_id", "course_cohort_id", "learner_id", "conversation_id", "transcript");
        assertThat(keys(event.get("payload").get("transcript").get(0))).containsExactlyInAnyOrder(
                "interaction_id", "position", "role", "content", "at", "outcome");
        assertThat(nonSnakeCaseKeys(event)).isEmpty();
    }

    @Test
    void aSnapshotWithoutConversationKeepsTheKeyAsAnExplicitNullToPreserveTheShape() throws Exception {
        // Decision: conversation_id stays in the payload and carries null when there is no tutor conversation.
        // The v8 contract does not require optional fields to be absent (that is the rule the Sandbox states
        // for its own event), and this shape is the one llm-service has been receiving; it is not changed here.
        TutorEvaluationSnapshot snapshot = new TutorEvaluationSnapshot(ATTEMPT, "challenge-1", COHORT, LEARNER,
                null, List.of());

        JsonNode payload = mapper.readTree(json(snapshot)).get("payload");

        assertThat(keys(payload)).contains("conversation_id");
        assertThat(payload.get("conversation_id").isNull()).isTrue();
    }

    @Test
    void aSnakeCaseScoreCalculatedEventIsParsedAndValidated() {
        String body = """
                {"event_id":"%s","event_type":"SCORE_CALCULATED","event_version":1,
                 "timestamp":"2026-10-09T12:00:00Z","producer":"tema-07-llm-service",
                 "payload":{"attempt_id":"%s","course_cohort_id":"%s","learner_id":"%s","score":87,
                   "dimensions":{"autonomy":80,"clarity":90,"progression":85,"compliance":88,"efficiency":92},
                   "evaluator":{"provider":"fake","model":"fake-evaluator-v1"},
                   "rubric_version_id":"d13396e1-0643-4c8f-b895-e88743790ad7","rubric_kind":"DEFAULT_INSTITUTIONAL"}}
                """.formatted(EVENT_ID, ATTEMPT, COHORT, LEARNER);

        LlmParsedScoreEvent parsed = parser.parse(record(body, "SCORE_CALCULATED")).orElseThrow();

        assertThat(parsed.attemptId()).isEqualTo(UUID.fromString(ATTEMPT));
        assertThat(parsed.courseCohortId()).isEqualTo(UUID.fromString(COHORT));
        assertThat(parsed.learnerId()).isEqualTo(UUID.fromString(LEARNER));
        assertThat(validator.validate("SCORE_CALCULATED", parsed.payload())).isEqualTo(87);
    }

    @Test
    void aSnakeCaseDeferredEventNeedsItsRetryInstant() {
        String body = """
                {"event_id":"%s","event_type":"SCORE_DEFERRED","event_version":1,
                 "timestamp":"2026-10-09T12:00:00Z","producer":"tema-07-llm-service",
                 "payload":{"attempt_id":"%s","course_cohort_id":"%s","learner_id":"%s",
                   "reason":"MODEL_UNAVAILABLE","retry_from":"2026-10-09T12:30:00Z"}}
                """.formatted(EVENT_ID, ATTEMPT, COHORT, LEARNER);

        LlmParsedScoreEvent parsed = parser.parse(record(body, "SCORE_DEFERRED")).orElseThrow();

        assertThat(validator.validate("SCORE_DEFERRED", parsed.payload())).isNull();
    }

    @Test
    void theCamelCaseTwinOfAScoreEventIsRejected() {
        String body = """
                {"eventId":"%s","eventType":"SCORE_CALCULATED","eventVersion":1,
                 "timestamp":"2026-10-09T12:00:00Z","producer":"tema-07-llm-service",
                 "payload":{"attemptId":"%s","courseCohortId":"%s","learnerId":"%s","score":87}}
                """.formatted(EVENT_ID, ATTEMPT, COHORT, LEARNER);

        assertThatThrownBy(() -> parser.parse(record(body, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @Test
    void aSnakeCaseEnvelopeWithCamelCasePayloadKeysIsRejected() {
        String body = """
                {"event_id":"%s","event_type":"SCORE_CALCULATED","event_version":1,
                 "timestamp":"2026-10-09T12:00:00Z","producer":"tema-07-llm-service",
                 "payload":{"attemptId":"%s","courseCohortId":"%s","learnerId":"%s"}}
                """.formatted(EVENT_ID, ATTEMPT, COHORT, LEARNER);

        assertThatThrownBy(() -> parser.parse(record(body, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessageContaining("attempt_id");
    }

    @Test
    void aScoreEventOfAnotherVersionIsRejected() {
        String body = scoreCalculated().replace("\"event_version\":1", "\"event_version\":2");

        assertThatThrownBy(() -> parser.parse(record(body, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class).hasMessage("event_version must be 1");
    }

    @Test
    void aSnakeCaseScoreEventWithoutAttemptIdIsRejected() {
        String body = scoreCalculated().replace("\"attempt_id\":\"" + ATTEMPT + "\",", "");

        assertThatThrownBy(() -> parser.parse(record(body, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class).hasMessageContaining("attempt_id");
    }

    @Test
    void unknownExtraPayloadFieldsAreTolerated() {
        String body = scoreCalculated().replace("\"score\":87", "\"score\":87,\"future_field\":{\"a\":1}");

        LlmParsedScoreEvent parsed = parser.parse(record(body, "SCORE_CALCULATED")).orElseThrow();

        assertThat(validator.validate("SCORE_CALCULATED", parsed.payload())).isEqualTo(87);
    }

    @Test
    void unknownExtraEnvelopeFieldsAreRejected() {
        String body = scoreCalculated().replace("\"producer\"", "\"extra\":true,\"producer\"");

        assertThatThrownBy(() -> parser.parse(record(body, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class).hasMessageContaining("six contract fields");
    }

    @Test
    void aCamelCaseEnvelopeWithASnakeCasePayloadIsRejected() {
        String body = scoreCalculated().replace("\"event_id\"", "\"eventId\"")
                .replace("\"event_type\"", "\"eventType\"").replace("\"event_version\"", "\"eventVersion\"");

        assertThatThrownBy(() -> parser.parse(record(body, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @Test
    void camelCaseScorePayloadKeysAreNotAcceptedByTheValidator() {
        String body = scoreCalculated().replace("\"rubric_kind\"", "\"rubricKind\"");
        LlmParsedScoreEvent parsed = parser.parse(record(body, "SCORE_CALCULATED")).orElseThrow();

        assertThatThrownBy(() -> validator.validate("SCORE_CALCULATED", parsed.payload()))
                .isInstanceOf(InvalidLlmEventException.class).hasMessage("rubric_kind is required");
    }

    private String scoreCalculated() {
        return """
                {"event_id":"%s","event_type":"SCORE_CALCULATED","event_version":1,
                 "timestamp":"2026-10-09T12:00:00Z","producer":"tema-07-llm-service",
                 "payload":{"attempt_id":"%s","course_cohort_id":"%s","learner_id":"%s","score":87,
                   "dimensions":{"autonomy":80,"clarity":90,"progression":85,"compliance":88,"efficiency":92},
                   "evaluator":{"provider":"fake","model":"fake-evaluator-v1"},
                   "rubric_version_id":"d13396e1-0643-4c8f-b895-e88743790ad7","rubric_kind":"DEFAULT_INSTITUTIONAL"}}
                """.formatted(EVENT_ID, ATTEMPT, COHORT, LEARNER);
    }

    private void assertEnvelope(JsonNode event) {
        assertThat(keys(event)).containsExactlyInAnyOrder(
                "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id",
                "payload");
        assertThat(event.get("organization_id").asText()).isEqualTo(ORGANIZATION);
        assertThat(event.get("event_type").asText()).isEqualTo("ATTEMPT_CLOSED");
        assertThat(event.get("event_version").isInt()).isTrue();
        assertThat(event.get("event_version").asInt()).isEqualTo(1);
        assertThat(event.get("timestamp").asText()).isEqualTo("2026-10-09T12:00:00Z");
    }

    /** Serializes the way {@code AttemptClosedOutboxService} stores the body of the outbox row. */
    private String json(Object payload) throws Exception {
        LlmEventEnvelope<Object> envelope = new LlmEventEnvelope<>(UUID.fromString(EVENT_ID), "ATTEMPT_CLOSED", 1,
                Instant.parse("2026-10-09T12:00:00Z"), "tema-05-practice-service",
                UUID.fromString(ORGANIZATION), payload);
        return mapper.writer().without(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .writeValueAsString(envelope);
    }

    private LlmScoreRecord record(String body, String type) {
        return new LlmScoreRecord(ATTEMPT, EVENT_ID, type, TRACE, "request", null, body);
    }

    private static List<String> keys(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<String> nonSnakeCaseKeys(JsonNode node) {
        List<String> offenders = new ArrayList<>();
        if (node.isObject()) {
            Iterator<String> names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (!SNAKE_CASE.matcher(name).matches()) {
                    offenders.add(name);
                }
                offenders.addAll(nonSnakeCaseKeys(node.get(name)));
            }
        } else if (node.isArray()) {
            node.forEach(element -> offenders.addAll(nonSnakeCaseKeys(element)));
        }
        return offenders;
    }
}
