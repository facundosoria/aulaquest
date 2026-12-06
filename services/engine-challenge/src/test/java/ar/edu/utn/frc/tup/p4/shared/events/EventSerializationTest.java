package ar.edu.utn.frc.tup.p4.shared.events;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

/** Wire format of the closure events, as published to the consumer teams. */
class EventSerializationTest {

    private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ATTEMPT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID STUDENT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID COURSE_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID CHALLENGE_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID PROFESSOR_ID = UUID.fromString("77777777-7777-7777-7777-777777777777");
    private static final Instant STARTED_AT = Instant.parse("2026-09-27T14:55:10Z");
    private static final Instant SUBMITTED_AT = Instant.parse("2026-09-27T15:18:50Z");
    private static final Instant COMPLETED_AT = Instant.parse("2026-09-27T15:30:00Z");

    private JsonMapper objectMapper;

    @BeforeEach
    void setUp() {
        // Same inclusion as a mapper that drops nulls: the contract must still publish them.
        objectMapper = JsonMapper.builder()
                .findAndAddModules()
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .changeDefaultPropertyInclusion(incl ->
                        incl.withValueInclusion(JsonInclude.Include.NON_NULL))
                .build();
    }

    @Test
    void completedEventFollowsThePublishedShape() {
        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(completedEvent()));

        assertThat(json.get("event_id").asText()).isEqualTo(EVENT_ID.toString());
        assertThat(json.get("event_type").asText()).isEqualTo(ChallengeEventTypes.CHALLENGE_COMPLETED);
        assertThat(json.get("event_version").asInt()).isEqualTo(1);
        assertThat(json.get("timestamp").asText()).isEqualTo("2026-09-27T15:30:00Z");
        assertThat(json.get("producer").asText()).isEqualTo("tema-03-challenges-service");

        JsonNode payload = json.get("payload");
        JsonNode resources = payload.get("resources");
        assertThat(resources.get("coins").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(resources.get("xp").asInt()).isEqualTo(250);
        assertThat(resources.get("add_live").asBoolean()).isFalse();
        assertThat(resources.get("subtract_live").asBoolean()).isFalse();
        assertThat(resources.get("active_item").isArray()).isTrue();
        assertThat(resources.get("active_item").get(0).asText()).isEqualTo(EVENT_ID.toString());

        assertThat(payload.get("id_user").asText()).isEqualTo(STUDENT_ID.toString());
        assertThat(payload.get("id_course").asText()).isEqualTo(COURSE_ID.toString());
        assertThat(payload.get("id_node").asText()).isEqualTo(NODE_ID.toString());
        assertThat(payload.get("id_attempt").asText()).isEqualTo(ATTEMPT_ID.toString());
        assertThat(payload.get("challenge_id").asText()).isEqualTo(CHALLENGE_ID.toString());
        assertThat(payload.get("challenge_version").asInt()).isEqualTo(2);
        assertThat(payload.get("challenge_type").asText()).isEqualTo("NORMAL");
        assertThat(payload.get("content_type").asText()).isEqualTo("PRACTICAL");
        assertThat(payload.get("difficulty").asText()).isEqualTo("MEDIUM");
        assertThat(payload.get("mandatory").asBoolean()).isTrue();
        assertThat(payload.get("performed_by_user_id").asText()).isEqualTo(STUDENT_ID.toString());
        assertThat(payload.get("performed_by_role").asText()).isEqualTo("STUDENT");

        JsonNode result = payload.get("result");
        assertThat(result.get("status").asText()).isEqualTo("APPROVED");
        assertThat(result.get("score").asInt()).isEqualTo(86);
        assertThat(result.get("max_score").asInt()).isEqualTo(100);
        assertThat(result.get("completed_at").asText()).isEqualTo("2026-09-27T15:30:00Z");
        assertThat(result.get("late").asBoolean()).isFalse();
        assertThat(result.get("attempt_number").asInt()).isEqualTo(1);
        assertThat(result.get("resolution_time").asDouble()).isEqualTo(1420.0);
        assertThat(result.get("started_at").asText()).isEqualTo("2026-09-27T14:55:10Z");
        assertThat(result.get("submitted_at").asText()).isEqualTo("2026-09-27T15:18:50Z");
        assertThat(result.get("approval_threshold").asInt()).isEqualTo(60);
        assertThat(result.get("max_attempts").asInt()).isEqualTo(3);
        assertThat(result.get("last_attempt").asBoolean()).isFalse();
        assertThat(result.get("closure_reason").isNull()).isTrue();
        assertThat(result.get("closure_detail").isNull()).isTrue();
        assertThat(result.get("cause").isNull()).isTrue();
    }

    @Test
    void maxScoreDisclosesANonDefaultPinnedScaleAndStaysNullWhenTheVersionIsUnavailable() {
        JsonNode scaled = objectMapper.readTree(objectMapper.writeValueAsString(
                completedEvent(new ChallengeClosureResult(
                        "APPROVED", 800, 1000, COMPLETED_AT, false, 1, 1420.0, STARTED_AT, SUBMITTED_AT,
                        600, 3, false, null, null, null, null), 2)));

        assertThat(scaled.at("/payload/result/score").asInt()).isEqualTo(800);
        assertThat(scaled.at("/payload/result/max_score").asInt()).isEqualTo(1000);

        JsonNode unavailable = objectMapper.readTree(objectMapper.writeValueAsString(
                completedEvent(new ChallengeClosureResult(
                        "APPROVED", 86, null, COMPLETED_AT, false, 1, 1420.0, STARTED_AT, SUBMITTED_AT,
                        60, 3, false, null, null, null, null), null)));

        assertThat(unavailable.at("/payload/challenge_version").isNull()).isTrue();
        assertThat(unavailable.at("/payload/result/max_score").isNull()).isTrue();
        assertThat(unavailable.at("/payload/result").has("max_score")).isTrue();
    }

    @Test
    void abortedEventHasTheSameShapeAndPublishesNullsExplicitly() {
        String completed = objectMapper.writeValueAsString(completedEvent());
        String aborted = objectMapper.writeValueAsString(abortedEvent());

        assertThat(keys(aborted)).isEqualTo(keys(completed));

        JsonNode payload = objectMapper.readTree(aborted).get("payload");
        assertThat(payload.get("performed_by_role").asText()).isEqualTo("PROFESSOR");
        assertThat(payload.get("resources").get("active_item").isArray()).isTrue();
        assertThat(payload.get("resources").get("active_item").isEmpty()).isTrue();
        JsonNode result = payload.get("result");
        assertThat(result.get("status").isNull()).isTrue();
        assertThat(result.get("score").isNull()).isTrue();
        assertThat(result.get("max_score").asInt()).isEqualTo(100);
        assertThat(result.get("submitted_at").isNull()).isTrue();
        assertThat(result.get("closure_reason").asText()).isEqualTo("CANCELLED");
        assertThat(result.get("closure_detail").asText()).isEqualTo("Wrong statement");
        assertThat(result.get("cause").isNull()).isTrue();
    }

    @Test
    void expiredEventPublishesTheIdentityNamesOfTheClosureEvents() {
        AttemptExpiredPayload payload = new AttemptExpiredPayload(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, "THEORETICAL", COMPLETED_AT, "SUBMIT");
        Event<AttemptExpiredPayload> event =
                new Event<>(EVENT_ID, ChallengeEventTypes.ATTEMPT_EXPIRED, COMPLETED_AT, TestOrganizations.TEST_ORGANIZATION, payload);

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(event));

        assertThat(json.get("event_type").asText()).isEqualTo(ChallengeEventTypes.ATTEMPT_EXPIRED);
        assertThat(json.get("event_version").asInt()).isEqualTo(1);
        JsonNode body = json.get("payload");
        assertThat(keys(body.toString())).containsExactly(
                "challenge_id", "content_type", "expired_at", "id_attempt", "id_course", "id_user",
                "on_time_limit");
        assertThat(body.get("id_attempt").asText()).isEqualTo(ATTEMPT_ID.toString());
        assertThat(body.get("id_user").asText()).isEqualTo(STUDENT_ID.toString());
        assertThat(body.get("id_course").asText()).isEqualTo(COURSE_ID.toString());
        assertThat(body.get("challenge_id").asText()).isEqualTo(CHALLENGE_ID.toString());
        assertThat(body.get("content_type").asText()).isEqualTo("THEORETICAL");
        assertThat(body.get("expired_at").asText()).isEqualTo("2026-09-27T15:30:00Z");
        assertThat(body.get("on_time_limit").asText()).isEqualTo("SUBMIT");
    }

    @Test
    void challengeArchivedEventFollowsThePublishedShape() {
        UUID eventId = UUID.fromString("8a2f5d0e-1c3b-4b6e-9f10-2d7c5e4a1b90");
        UUID challengeId = UUID.fromString("3f2504e0-4f89-11d3-9a0c-0305e82c3301");
        UUID performedByUserId = UUID.fromString("187be988-ad24-43b7-851e-d3a95bd75e22");
        Instant archivedAt = Instant.parse("2026-10-17T15:00:00Z");

        ChallengeArchivedPayload payload = new ChallengeArchivedPayload(challengeId, archivedAt, performedByUserId);
        Event<ChallengeArchivedPayload> event = new Event<>(eventId, ChallengeEventTypes.CHALLENGE_ARCHIVED, archivedAt, TestOrganizations.TEST_ORGANIZATION, payload);

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(event));

        assertThat(json.get("event_id").asText()).isEqualTo(eventId.toString());
        assertThat(json.get("event_type").asText()).isEqualTo(ChallengeEventTypes.CHALLENGE_ARCHIVED);
        assertThat(json.get("event_version").asInt()).isEqualTo(1);
        assertThat(json.get("timestamp").asText()).isEqualTo("2026-10-17T15:00:00Z");
        assertThat(json.get("producer").asText()).isEqualTo("tema-03-challenges-service");

        JsonNode payloadJson = json.get("payload");
        assertThat(payloadJson.get("challenge_id").asText()).isEqualTo(challengeId.toString());
        assertThat(payloadJson.get("archived_at").asText()).isEqualTo("2026-10-17T15:00:00Z");
        assertThat(payloadJson.get("performed_by_user_id").asText()).isEqualTo(performedByUserId.toString());
        assertThat(keys(payloadJson.toString())).containsExactly("archived_at", "challenge_id", "performed_by_user_id");
    }

    @Test
    void challengeArchivedEventOmitsPerformedByUserIdWhenNull() {
        UUID eventId = UUID.fromString("8a2f5d0e-1c3b-4b6e-9f10-2d7c5e4a1b90");
        UUID challengeId = UUID.fromString("3f2504e0-4f89-11d3-9a0c-0305e82c3301");
        Instant archivedAt = Instant.parse("2026-10-17T15:00:00Z");

        ChallengeArchivedPayload payload = new ChallengeArchivedPayload(challengeId, archivedAt, null);
        Event<ChallengeArchivedPayload> event = new Event<>(eventId, ChallengeEventTypes.CHALLENGE_ARCHIVED, archivedAt, TestOrganizations.TEST_ORGANIZATION, payload);

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(event));
        JsonNode payloadJson = json.get("payload");

        assertThat(payloadJson.get("challenge_id").asText()).isEqualTo(challengeId.toString());
        assertThat(payloadJson.get("archived_at").asText()).isEqualTo("2026-10-17T15:00:00Z");
        assertThat(payloadJson.has("performed_by_user_id")).isFalse();
        assertThat(keys(payloadJson.toString())).containsExactly("archived_at", "challenge_id");
    }

    @Test
    void doesNotPublishLegacyFields() {
        String json = objectMapper.writeValueAsString(completedEvent());

        assertThat(json)
                .doesNotContain("\"eventId\"")
                .doesNotContain("\"eventType\"")
                .doesNotContain("\"eventVersion\"")
                .doesNotContain("\"studentId\"")
                .doesNotContain("\"verdict\"")
                .doesNotContain("\"occurredAt\"");
    }

    @Test
    void publishesEveryEnvelopeAndPayloadKeyInSnakeCase() {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(completedEvent()));
        Set<String> keys = new TreeSet<>();
        collectKeys(event, keys);

        assertThat(keys).contains("event_id", "event_type", "event_version", "id_user", "id_attempt",
                        "add_live", "approval_threshold")
                .allSatisfy(key -> assertThat(key).matches("[a-z]+(_[a-z]+)*"));
    }

    @Test
    void attemptExpiredPayloadSerializesWithCanonicalSnakeCaseContract() {
        AttemptExpiredPayload payload = new AttemptExpiredPayload(
                ATTEMPT_ID,
                CHALLENGE_ID,
                STUDENT_ID,
                COURSE_ID,
                "THEORETICAL",
                COMPLETED_AT,
                "CLOSE");

        Event<AttemptExpiredPayload> event = new Event<>(
                EVENT_ID,
                ChallengeEventTypes.ATTEMPT_EXPIRED,
                COMPLETED_AT,
                TestOrganizations.TEST_ORGANIZATION, payload);

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(event));

        assertThat(json.get("event_id").asText()).isEqualTo(EVENT_ID.toString());
        assertThat(json.get("event_type").asText()).isEqualTo(ChallengeEventTypes.ATTEMPT_EXPIRED);
        assertThat(json.get("producer").asText()).isEqualTo("tema-03-challenges-service");

        JsonNode payloadNode = json.get("payload");
        assertThat(payloadNode.get("id_attempt").asText()).isEqualTo(ATTEMPT_ID.toString());
        assertThat(payloadNode.get("challenge_id").asText()).isEqualTo(CHALLENGE_ID.toString());
        assertThat(payloadNode.get("id_user").asText()).isEqualTo(STUDENT_ID.toString());
        assertThat(payloadNode.get("id_course").asText()).isEqualTo(COURSE_ID.toString());
        assertThat(payloadNode.get("content_type").asText()).isEqualTo("THEORETICAL");
        assertThat(payloadNode.get("expired_at").asText()).isEqualTo("2026-09-27T15:30:00Z");
        assertThat(payloadNode.get("on_time_limit").asText()).isEqualTo("CLOSE");
    }

    private static void collectKeys(JsonNode node, Set<String> keys) {
        for (Map.Entry<String, JsonNode> field : node.properties()) {
            keys.add(field.getKey());
            collectKeys(field.getValue(), keys);
        }
    }

    private static Event<ChallengeClosurePayload> completedEvent() {
        return completedEvent(new ChallengeClosureResult(
                "APPROVED", 86, 100, COMPLETED_AT, false, 1, 1420.0, STARTED_AT, SUBMITTED_AT,
                60, 3, false, null, null, null, null), 2);
    }

    private static Event<ChallengeClosurePayload> completedEvent(
            ChallengeClosureResult result, Integer challengeVersion) {
        ChallengeClosurePayload payload = new ChallengeClosurePayload(
                new ChallengeClosureResources(new BigDecimal("100.00"), 250, false, false, List.of(EVENT_ID.toString())),
                STUDENT_ID, COURSE_ID, NODE_ID, ATTEMPT_ID, CHALLENGE_ID, challengeVersion,
                "NORMAL", "PRACTICAL", "MEDIUM", true,
                STUDENT_ID, ClosurePerformer.ROLE_STUDENT, result, null);
        return new Event<>(EVENT_ID, ChallengeEventTypes.CHALLENGE_COMPLETED, COMPLETED_AT, TestOrganizations.TEST_ORGANIZATION, payload);
    }

    private static Event<ChallengeClosurePayload> abortedEvent() {
        ChallengeClosurePayload payload = new ChallengeClosurePayload(
                new ChallengeClosureResources(new BigDecimal("0.00"), 0, false, false, List.of()),
                STUDENT_ID, COURSE_ID, NODE_ID, ATTEMPT_ID, CHALLENGE_ID, 2,
                "NORMAL", "THEORETICAL", "BASIC", false,
                PROFESSOR_ID, ClosurePerformer.ROLE_PROFESSOR,
                new ChallengeClosureResult(
                        null, null, 100, COMPLETED_AT, false, 2, null, STARTED_AT, null,
                        60, 3, false, "CANCELLED", "Wrong statement", null, null), null);
        return new Event<>(EVENT_ID, ChallengeEventTypes.CHALLENGE_ABORTED, COMPLETED_AT, TestOrganizations.TEST_ORGANIZATION, payload);
    }

    @SuppressWarnings("unchecked")
    private Set<String> keys(String json) {
        return keys("", objectMapper.readValue(json, Map.class));
    }

    @SuppressWarnings("unchecked")
    private static Set<String> keys(String prefix, Map<String, Object> node) {
        Set<String> keys = new TreeSet<>();
        node.forEach((key, value) -> {
            keys.add(prefix + key);
            if (value instanceof Map<?, ?> child) {
                keys.addAll(keys(prefix + key + ".", (Map<String, Object>) child));
            }
        });
        return keys;
    }
}
