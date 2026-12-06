package ar.edu.utn.frc.tup.p4.shared.events;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Validates the serialized closure events against docs/contracts/eventos-cierre-schema.json (G09-HU22). */
class ClosureEventSchemaValidationTest {
    private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ATTEMPT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID STUDENT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID COURSE_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID CHALLENGE_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final Instant STARTED_AT = Instant.parse("2026-09-27T14:55:10Z");
    private static final Instant SUBMITTED_AT = Instant.parse("2026-09-27T15:18:50Z");
    private static final Instant COMPLETED_AT = Instant.parse("2026-09-27T15:30:00Z");

    private static ObjectMapper objectMapper;
    private static JsonSchema schema;

    @BeforeAll
    static void loadSchema() throws Exception {
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(Path.of("docs/contracts/eventos-cierre-schema.json").toUri());
    }

    @Test
    void completedEventMatchesTheSchema() throws Exception {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(completedEvent()));

        assertThat(schema.validate(event)).as("schema violations").isEmpty();
    }

    @Test
    void completedEventWithBonusesMatchesTheSchema() throws Exception {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(completedEventWithBonuses(
                List.of(ChallengeClosureBonus.of("DAILY_GOAL", 100, 50),
                        ChallengeClosureBonus.of("DAILY_STREAK", 40, 20),
                        ChallengeClosureBonus.of("CHALLENGE_STREAK", 10, 5)))));

        assertThat(schema.validate(event)).as("schema violations").isEmpty();
    }

    @Test
    void anEventWrittenBeforeTheBreakdownStillMatchesTheSchema() throws Exception {
        ObjectNode event = (ObjectNode) objectMapper.readTree(objectMapper.writeValueAsString(completedEvent()));
        ((ObjectNode) event.get("payload").get("resources")).remove("bonuses");

        assertThat(schema.validate(event)).as("schema violations").isEmpty();
    }

    @Test
    void anUnknownBonusTypeViolatesTheSchema() throws Exception {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(completedEventWithBonuses(
                List.of(ChallengeClosureBonus.of("WEEKLY_GOAL", 10, 1)))));

        assertThat(schema.validate(event)).as("expected a bonus type violation").isNotEmpty();
    }

    @Test
    void aNegativeBonusViolatesTheSchema() throws Exception {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(completedEventWithBonuses(
                List.of(new ChallengeClosureBonus("DAILY_GOAL", new BigDecimal("-1.00"), 1)))));

        assertThat(schema.validate(event)).as("expected a minimum violation").isNotEmpty();
    }

    @Test
    void aBonusWithoutXpViolatesTheSchema() throws Exception {
        ObjectNode event = (ObjectNode) objectMapper.readTree(objectMapper.writeValueAsString(
                completedEventWithBonuses(List.of(ChallengeClosureBonus.of("DAILY_GOAL", 10, 1)))));
        ((ObjectNode) event.get("payload").get("resources").get("bonuses").get(0)).remove("xp");

        assertThat(schema.validate(event)).as("expected a required xp violation").isNotEmpty();
    }

    @Test
    void tutorialFlagIsOmittedOrTrueAndBothMatchTheSchema() throws Exception {
        JsonNode normal = objectMapper.readTree(objectMapper.writeValueAsString(completedEvent()));
        assertThat(normal.at("/payload").has("ide_tutorial")).isFalse();

        Event<ChallengeClosurePayload> base = completedEvent();
        ChallengeClosurePayload p = base.payload();
        Event<ChallengeClosurePayload> tutorial = new Event<>(base.eventId(), base.eventType(), base.timestamp(),
                TestOrganizations.TEST_ORGANIZATION, new ChallengeClosurePayload(p.resources(), p.userId(),
                        p.courseId(), p.nodeId(), p.attemptId(), p.challengeId(), p.challengeVersion(),
                        p.challengeType(), p.contentType(), p.difficulty(), p.mandatory(), p.performedByUserId(),
                        p.performedByRole(), p.result(), Boolean.TRUE));
        JsonNode flagged = objectMapper.readTree(objectMapper.writeValueAsString(tutorial));

        assertThat(schema.validate(flagged)).as("schema violations").isEmpty();
        assertThat(flagged.at("/payload/ide_tutorial").asBoolean()).isTrue();
    }

    @Test
    void abortedEventMatchesTheSchema() throws Exception {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(abortedEvent()));

        assertThat(schema.validate(event)).as("schema violations").isEmpty();
        assertThat(event.get("event_version").asInt()).isEqualTo(1);
        assertThat(event.at("/payload/result/cause").asText()).isEqualTo("TIME_LIMIT_CLOSE");
    }

    @Test
    void maxScoreOnAnotherScaleAndUnavailableVersionBothMatchTheSchema() throws Exception {
        JsonNode scaled = objectMapper.readTree(objectMapper.writeValueAsString(completedEvent(800, 1000, 2)));

        assertThat(schema.validate(scaled)).as("schema violations at scale 1000").isEmpty();
        assertThat(scaled.at("/payload/result/score").asInt()).isEqualTo(800);
        assertThat(scaled.at("/payload/result/max_score").asInt()).isEqualTo(1000);

        JsonNode unavailable = objectMapper.readTree(objectMapper.writeValueAsString(completedEvent(86, null, null)));

        assertThat(schema.validate(unavailable)).as("schema violations without a pinned version").isEmpty();
        assertThat(unavailable.at("/payload/challenge_version").isNull()).isTrue();
        assertThat(unavailable.at("/payload/result/max_score").isNull()).isTrue();
    }

    @Test
    void explicitMinimumVetoRequiresDisapprovalButAbsenceAndNullRemainLegacy() throws Exception {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(completedEvent()));
        ObjectNode result = (ObjectNode) event.at("/payload/result");
        assertThat(result.has("required_minimums_met")).as("legacy results keep the key as explicit null").isTrue();
        assertThat(result.get("required_minimums_met").isNull()).isTrue();
        result.put("required_minimums_met", false);
        assertThat(schema.validate(event)).isNotEmpty();
        result.put("status", "DISAPPROVE");
        assertThat(schema.validate(event)).isEmpty();
        result.put("required_minimums_met", "false");
        assertThat(schema.validate(event)).isNotEmpty();
        result.putNull("required_minimums_met");
        result.put("status", "APPROVED");
        assertThat(schema.validate(event)).isEmpty();
        result.remove("required_minimums_met");
        assertThat(schema.validate(event)).as("the published invariant requires the key").isNotEmpty();
    }

    @Test
    void missingRequiredFieldFailsValidation() throws Exception {
        ObjectNode event = (ObjectNode) objectMapper.readTree(objectMapper.writeValueAsString(completedEvent()));
        event.remove("producer");

        Set<ValidationMessage> violations = schema.validate(event);

        assertThat(violations).as("expected a required-field violation").isNotEmpty();
    }

    @Test
    void unknownEventTypeFailsValidation() throws Exception {
        ObjectNode event = (ObjectNode) objectMapper.readTree(objectMapper.writeValueAsString(completedEvent()));
        event.put("event_type", "CHALLENGE_PUBLISHED");

        Set<ValidationMessage> violations = schema.validate(event);

        assertThat(violations).as("expected an event_type violation").isNotEmpty();
    }

    private Event<ChallengeClosurePayload> completedEvent() {
        return completedEvent(86, 100, 2);
    }

    private Event<ChallengeClosurePayload> completedEvent(int score, Integer maxScore, Integer challengeVersion) {
        return completedEvent(score, maxScore, challengeVersion, List.of());
    }

    private Event<ChallengeClosurePayload> completedEventWithBonuses(List<ChallengeClosureBonus> bonuses) {
        return completedEvent(86, 100, 2, bonuses);
    }

    private Event<ChallengeClosurePayload> completedEvent(int score, Integer maxScore, Integer challengeVersion,
            List<ChallengeClosureBonus> bonuses) {
        ChallengeClosureResources resources = new ChallengeClosureResources(
                new BigDecimal("250.00"), 250, false, false, List.of(EVENT_ID.toString()), bonuses);
        ChallengeClosureResult result = new ChallengeClosureResult(
                AttemptClosureEventAssembler.STATUS_APPROVED, score, maxScore, COMPLETED_AT, false, 1, 1240.0,
                STARTED_AT, SUBMITTED_AT, 60, 3, false, null, null, null, null);
        ChallengeClosurePayload payload = new ChallengeClosurePayload(
                resources, STUDENT_ID, COURSE_ID, NODE_ID, ATTEMPT_ID, CHALLENGE_ID, challengeVersion,
                "NORMAL", "PRACTICAL", "MEDIUM", true, STUDENT_ID, ClosurePerformer.ROLE_STUDENT, result, null);
        return new Event<>(EVENT_ID, ChallengeEventTypes.CHALLENGE_COMPLETED, COMPLETED_AT, TestOrganizations.TEST_ORGANIZATION, payload);
    }

    private Event<ChallengeClosurePayload> abortedEvent() {
        ChallengeClosureResources resources = new ChallengeClosureResources(
                BigDecimal.ZERO.setScale(2), 0, false, false, List.of());
        ChallengeClosureResult result = new ChallengeClosureResult(
                null, null, 100, COMPLETED_AT, false, 1, null,
                STARTED_AT, null, 60, 3, false, "EXPIRED", null, ClosureCause.TIME_LIMIT_CLOSE, null);
        ChallengeClosurePayload payload = new ChallengeClosurePayload(
                resources, STUDENT_ID, COURSE_ID, NODE_ID, ATTEMPT_ID, CHALLENGE_ID, 2,
                "NORMAL", "PRACTICAL", "MEDIUM", true, null, ClosurePerformer.ROLE_SYSTEM, result, null);
        return new Event<>(EVENT_ID, ChallengeEventTypes.CHALLENGE_ABORTED, COMPLETED_AT, TestOrganizations.TEST_ORGANIZATION, payload);
    }
}
