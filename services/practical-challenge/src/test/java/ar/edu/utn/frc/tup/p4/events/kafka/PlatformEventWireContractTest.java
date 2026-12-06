package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the exact JSON of every event this service publishes on
 * {@code challenges.events}: the body the outbox stores and the dispatcher
 * sends verbatim.
 * The names are the ones the Motor reads (tpi-engine-challenge
 * {@code ChallengeEventListener}) and the ones {@code contratos-kafka}
 * version 13 requires: {@code snake_case} everywhere, no camelCase alias.
 */
class PlatformEventWireContractTest {

    private static final Instant WHEN = Instant.parse("2026-10-11T12:34:56.789Z");
    private static final String PRODUCER = "practical-challenge-service";
    private static final UUID ORGANIZATION = UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b");
    private static final String ATTEMPT_ID = "8832d775-8325-41bd-9088-dddb4d71f360";
    private static final UUID CORRECTION_ID = UUID.fromString("3c1f6a52-6d0b-4b7e-9a58-2f4c7d1e9b10");
    private static final String CHALLENGE_ID = "00943db8-7380-4ad5-9e36-c99984ea155e";
    private static final Pattern SNAKE_CASE = Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*");
    private static final List<CorrectedCriterion> BREAKDOWN = List.of(
            new CorrectedCriterion("functional_correctness", "Works", new BigDecimal("70.00"), new BigDecimal("90")),
            new CorrectedCriterion("code_quality", "Quality", new BigDecimal("30.00"), new BigDecimal("65")));
    private static final Set<String> ENVELOPE_KEYS = Set.of(
            "event_id", "event_type", "event_version", "timestamp", "producer", "payload", "organization_id");

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final UUID eventId = UUID.fromString("7a3e813f-b88c-4cf2-9e8a-0d8591ef528c");

    @Test
    void attemptFinalizedCarriesTheKeysTheMotorReads() {
        JsonNode json = wire(envelope("ATTEMPT_FINALIZED", new AttemptFinalizedPayload(ATTEMPT_ID, WHEN)));

        assertEnvelope(json, "ATTEMPT_FINALIZED");
        JsonNode payload = json.get("payload");
        assertThat(keys(payload)).containsExactlyInAnyOrder("attempt_id", "submitted_at", "course_id",
                "course_cohort_id", "student_id", "challenge_id", "deadline", "is_late");
        assertThat(UUID.fromString(payload.get("attempt_id").stringValue()))
                .isEqualTo(UUID.fromString(ATTEMPT_ID));
        assertThat(payload.get("submitted_at").isString()).isTrue();
        assertThat(Instant.parse(payload.get("submitted_at").stringValue())).isEqualTo(WHEN);
    }

    @Test
    void challengeCorrectedCarriesTheQualityAsAJsonNumber() {
        JsonNode json = wire(envelope("CHALLENGE_CORRECTED",
                new ChallengeCorrectedPayload(ATTEMPT_ID, new BigDecimal("87.50"), "COMPLETED", CORRECTION_ID)));

        assertEnvelope(json, "CHALLENGE_CORRECTED");
        JsonNode payload = json.get("payload");
        assertThat(keys(payload)).containsExactlyInAnyOrder("attempt_id", "quality", "status", "correction_id",
                "criteria", "course_id", "course_cohort_id", "student_id", "challenge_id", "feedback_language");
        assertThat(payload.get("criteria").isNull()).isTrue();
        assertThat(UUID.fromString(payload.get("attempt_id").stringValue()))
                .isEqualTo(UUID.fromString(ATTEMPT_ID));
        assertThat(payload.get("quality").isNumber()).isTrue();
        assertThat(payload.get("quality").decimalValue()).isBetween(BigDecimal.ZERO, new BigDecimal("100"));
        assertThat(payload.get("quality").decimalValue().stripTrailingZeros().scale()).isLessThanOrEqualTo(2);
        assertThat(payload.get("quality").decimalValue()).isEqualByComparingTo("87.50");
        assertThat(payload.get("status").stringValue()).isEqualTo("COMPLETED");
        assertThat(UUID.fromString(payload.get("correction_id").stringValue())).isEqualTo(CORRECTION_ID);
    }

    @ParameterizedTest
    @CsvSource({"NO_COMPILE", "ERROR"})
    void aQualityWithoutAGradeIsKeptAsAnExplicitNullToPreserveTheShape(String status) {
        JsonNode json = wire(envelope("CHALLENGE_CORRECTED",
                new ChallengeCorrectedPayload(ATTEMPT_ID, null, status, CORRECTION_ID)));

        assertEnvelope(json, "CHALLENGE_CORRECTED");
        JsonNode payload = json.get("payload");
        assertThat(UUID.fromString(payload.get("attempt_id").stringValue()))
                .isEqualTo(UUID.fromString(ATTEMPT_ID));
        assertThat(keys(payload)).containsExactlyInAnyOrder("attempt_id", "quality", "status", "correction_id",
                "criteria", "course_id", "course_cohort_id", "student_id", "challenge_id", "feedback_language");
        assertThat(payload.get("status").stringValue()).isEqualTo(status);
        assertThat(payload.get("quality").isNull()).isTrue();
        assertThat(payload.get("criteria").isNull()).isTrue();
        assertThat(payload.get("correction_id").stringValue()).isEqualTo(CORRECTION_ID.toString());
    }

    @Test
    void aRubricGradeCarriesTheBreakdownMotorRecalculatesFrom() {
        JsonNode json = wire(envelope("CHALLENGE_CORRECTED", new ChallengeCorrectedPayload(ATTEMPT_ID,
                new BigDecimal("82.50"), "COMPLETED", null, BREAKDOWN)));

        assertEnvelope(json, "CHALLENGE_CORRECTED");
        JsonNode criteria = json.get("payload").get("criteria");
        assertThat(criteria.isArray()).isTrue();
        assertThat(criteria.size()).isEqualTo(2);
        JsonNode first = criteria.get(0);
        assertThat(keys(first)).containsExactlyInAnyOrder("criterion_id", "label", "weight", "score", "source",
                "description", "feedback", "scoring_guidance");
        assertThat(first.get("criterion_id").stringValue()).isEqualTo("functional_correctness");
        assertThat(first.get("label").stringValue()).isEqualTo("Works");
        assertThat(first.get("weight").isNumber()).isTrue();
        assertThat(first.get("weight").decimalValue()).isEqualByComparingTo("70.00");
        assertThat(first.get("score").isNumber()).isTrue();
        assertThat(first.get("score").decimalValue()).isEqualByComparingTo("90");
        assertThat(criteria.get(1).get("criterion_id").stringValue()).isEqualTo("code_quality");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2026-10-11T12:34:56Z|2026-10-11T12:34:56Z",
            "2026-10-11T12:34:56.789Z|2026-10-11T12:34:56.789Z",
            "2026-10-11T12:34:56.123456Z|2026-10-11T12:34:56.123456Z",
            "2026-10-11T12:34:56.123456789Z|2026-10-11T12:34:56.123456789Z"})
    void instantsAreWrittenAsIso8601UtcTextAtAnyPrecision(String instant, String expected) {
        String raw = raw(envelope("ATTEMPT_FINALIZED",
                new AttemptFinalizedPayload(ATTEMPT_ID, Instant.parse(instant))));

        assertThat(raw).contains("\"submitted_at\":\"" + expected + "\"");
        assertThat(Instant.parse(mapper.readTree(raw).get("payload").get("submitted_at").stringValue()))
                .isEqualTo(Instant.parse(instant));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"87.50|87.50", "100.00|100.00", "0.00|0.00", "0|0", "1E+2|100",
            "1.5E+1|15", "0.0000001|0.0000001"})
    void theQualityIsAPlainDecimalNumberNeverInScientificNotation(String quality, String expected) {
        // Serializer-only precision coverage; Engine accepts at most two meaningful decimal places.
        String raw = raw(envelope("CHALLENGE_CORRECTED",
                new ChallengeCorrectedPayload(ATTEMPT_ID, new BigDecimal(quality), "COMPLETED")));

        assertThat(raw).contains("\"quality\":" + expected + ",");
    }

    @Test
    void aPlanCorrectionPinsWhetherEveryOriginalMinimumWasMet() {
        JsonNode unmet = wire(envelope("CHALLENGE_CORRECTED",
                new ChallengeCorrectedPayload(ATTEMPT_ID, new BigDecimal("94.90"), "COMPLETED", CORRECTION_ID, false)));
        JsonNode met = wire(envelope("CHALLENGE_CORRECTED",
                new ChallengeCorrectedPayload(ATTEMPT_ID, new BigDecimal("94.90"), "COMPLETED", CORRECTION_ID, true)));

        assertThat(keys(unmet.get("payload"))).containsExactlyInAnyOrder(
                "attempt_id", "quality", "status", "correction_id", "criteria", "required_minimums_met",
                "course_id", "course_cohort_id", "student_id", "challenge_id", "feedback_language");
        assertThat(unmet.get("payload").get("criteria").isNull()).isTrue();
        assertThat(unmet.get("payload").get("required_minimums_met").isBoolean()).isTrue();
        assertThat(unmet.get("payload").get("required_minimums_met").booleanValue()).isFalse();
        // The veto is a verdict fact, never a different grade.
        assertThat(unmet.get("payload").get("quality").decimalValue()).isEqualByComparingTo("94.90");
        assertThat(met.get("payload").get("required_minimums_met").booleanValue()).isTrue();
    }

    @Test
    void aLegacyCorrectionOmitsTheConstraintInsteadOfSendingAnExplicitNull() {
        JsonNode legacy = wire(envelope("CHALLENGE_CORRECTED",
                new ChallengeCorrectedPayload(ATTEMPT_ID, new BigDecimal("87.50"), "COMPLETED", CORRECTION_ID)));

        assertThat(keys(legacy.get("payload")))
                .containsExactlyInAnyOrder("attempt_id", "quality", "status", "correction_id", "criteria",
                        "course_id", "course_cohort_id", "student_id", "challenge_id", "feedback_language");
        assertThat(legacy.get("payload").get("criteria").isNull()).isTrue();
        assertThat(legacy.get("payload").has("required_minimums_met")).isFalse();
    }

    @Test
    void bothAdditiveFieldsSerializeIndependentlyAndTogether() {
        JsonNode json = wire(envelope("CHALLENGE_CORRECTED", new ChallengeCorrectedPayload(ATTEMPT_ID,
                new BigDecimal("82.50"), "COMPLETED", CORRECTION_ID, BREAKDOWN, true)));

        JsonNode payload = json.get("payload");
        assertThat(payload.get("criteria").isArray()).isTrue();
        assertThat(payload.get("required_minimums_met").booleanValue()).isTrue();
    }

    @Test
    void practicalContentPersistedCarriesTheChallengeAndContentIds() {
        JsonNode json = wire(envelope("PRACTICAL_CONTENT_PERSISTED",
                new PracticalContentPersistedPayload(CHALLENGE_ID, "4f2a9c1e7b3d5a6f8e0c1b2d3a4f5e6d7c8b9a0f")));

        assertEnvelope(json, "PRACTICAL_CONTENT_PERSISTED");
        JsonNode payload = json.get("payload");
        assertThat(keys(payload)).containsExactlyInAnyOrder("challenge_id", "content_id");
        assertThat(UUID.fromString(payload.get("challenge_id").stringValue()))
                .isEqualTo(UUID.fromString(CHALLENGE_ID));
    }

    @Test
    void gradeRectifiedCarriesTheKeysAndRulesMotorValidates() {
        UUID auditId = UUID.fromString("5d2c1e0a-9b4f-4f6e-8a31-7c0b2d9e4f11");
        JsonNode json = wire(envelope("CHALLENGE_GRADE_RECTIFIED", new GradeRectifiedPayload(ATTEMPT_ID, 2,
                new BigDecimal("70.00"), new BigDecimal("80.50"), auditId, "Missing semicolon.", "teacher-1", WHEN, null)));

        assertEnvelope(json, "CHALLENGE_GRADE_RECTIFIED");
        JsonNode payload = json.get("payload");
        assertThat(keys(payload)).containsExactlyInAnyOrder("attempt_id", "grade_revision", "previous_quality",
                "quality", "audit_id", "reason", "performed_by_user_id", "rectified_at");
        assertThat(payload.get("grade_revision").isInt()).isTrue();
        assertThat(payload.get("grade_revision").intValue()).isEqualTo(2);
        assertThat(payload.get("quality").isNumber()).isTrue();
        assertThat(payload.get("quality").decimalValue()).isEqualByComparingTo("80.50");
        assertThat(payload.get("previous_quality").decimalValue()).isEqualByComparingTo("70.00");
        assertThat(UUID.fromString(payload.get("audit_id").stringValue())).isEqualTo(auditId);
        assertThat(payload.get("performed_by_user_id").stringValue()).isEqualTo("teacher-1");
        assertThat(Instant.parse(payload.get("rectified_at").stringValue())).isEqualTo(WHEN);
    }

    @Test
    void gradeRectifiedCarriesTheMinimumsWaiverOnlyWhenTheRevisionWaivesThem() {
        JsonNode json = wire(envelope("CHALLENGE_GRADE_RECTIFIED", new GradeRectifiedPayload(ATTEMPT_ID, 2,
                new BigDecimal("70.00"), new BigDecimal("80.50"), UUID.randomUUID(), "Minimums waived.", "teacher-1",
                WHEN, true)));

        assertThat(json.get("payload").get("minimums_waived").isBoolean()).isTrue();
        assertThat(json.get("payload").get("minimums_waived").booleanValue()).isTrue();
    }

    @Test
    void noEventCarriesACamelCaseKeyAtAnyDepth() {
        Object[] events = {
                new GradeRectifiedPayload(ATTEMPT_ID, 2, BigDecimal.ONE, BigDecimal.TEN, UUID.randomUUID(), "r", "u",
                        WHEN, null),
                new AttemptFinalizedPayload(ATTEMPT_ID, WHEN),
                new ChallengeCorrectedPayload(ATTEMPT_ID, BigDecimal.TEN, "COMPLETED", CORRECTION_ID),
                new ChallengeCorrectedPayload(ATTEMPT_ID, new BigDecimal("82.50"), "COMPLETED", null, BREAKDOWN),
                new PracticalContentPersistedPayload(CHALLENGE_ID, "content-1")
        };
        for (Object payload : events) {
            Set<String> offenders = new HashSet<>();
            collectNonSnakeCase(wire(envelope("ANY_EVENT", payload)), offenders);
            assertThat(offenders).as(payload.getClass().getSimpleName()).isEmpty();
        }
    }

    @Test
    void thePlatformProducerShipsPlainJsonTextWithoutJavaTypeHeaders() {
        var configuration = new PlatformEventBusKafkaConfiguration();
        var factory = configuration.platformEventBusProducerFactory(new KafkaProperties(),
                new PlatformEventBusProperties());
        var template = configuration.platformEventBusTemplate(factory);

        assertThat(factory.getKeySerializer()).isInstanceOf(StringSerializer.class);
        assertThat(factory.getValueSerializer()).isInstanceOf(StringSerializer.class);
        assertThat(raw(envelope("ATTEMPT_FINALIZED", new AttemptFinalizedPayload(ATTEMPT_ID, WHEN))))
                .doesNotContain("__TypeId__", "@class");
    }

    private void assertEnvelope(JsonNode json, String eventType) {
        assertThat(keys(json)).containsExactlyInAnyOrderElementsOf(ENVELOPE_KEYS);
        // Consumer organization boundary: Engine develop, 17bc274c8bc40b7e201d88d137708402aea45a0d.
        assertThat(UUID.fromString(json.get("event_id").stringValue())).isEqualTo(eventId);
        assertThat(json.get("event_type").stringValue()).isEqualTo(eventType);
        assertThat(json.get("event_version").isInt()).isTrue();
        assertThat(json.get("event_version").intValue()).isEqualTo(1);
        assertThat(json.get("timestamp").isString()).isTrue();
        assertThat(json.get("timestamp").stringValue()).isEqualTo("2026-10-11T12:34:56.789Z");
        assertThat(json.get("producer").stringValue())
                .isIn("practical-challenge-service", "theoretical-challenge-service");
        assertThat(json.get("producer").stringValue()).isEqualTo(PRODUCER);
        assertThat(json.get("organization_id").stringValue()).isEqualTo(ORGANIZATION.toString());
    }

    private EventEnvelope<Object> envelope(String eventType, Object payload) {
        return new EventEnvelope<>(eventId, eventType, 1, WHEN, PRODUCER, payload, ORGANIZATION);
    }

    private JsonNode wire(Object event) {
        return mapper.readTree(bytes(event));
    }

    private String raw(Object event) {
        return new String(bytes(event), StandardCharsets.UTF_8);
    }

    private byte[] bytes(Object event) {
        return PlatformEventOutboxService.wireMapper().writeValueAsString(event).getBytes(StandardCharsets.UTF_8);
    }

    private static Set<String> keys(JsonNode node) {
        return new HashSet<>(node.propertyNames());
    }

    private static void collectNonSnakeCase(JsonNode node, Set<String> offenders) {
        for (String name : node.propertyNames()) {
            if (!SNAKE_CASE.matcher(name).matches()) {
                offenders.add(name);
            }
            collectNonSnakeCase(node.get(name), offenders);
        }
    }
}
