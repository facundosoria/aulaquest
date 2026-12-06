package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract tests for {@link GradeRectifiedPayload} and {@link RectifiedCriterion}, verifying
 * backwards-compatible global payloads, snake_case wire keys, explicit NON_NULL omissions,
 * absence of local {@code edited}, and Motor v1 invariants for both CRITERION and DIMENSION kinds.
 */
class GradeRectifiedPayloadContractTest {

    private static final String ATTEMPT_ID = "8832d775-8325-41bd-9088-dddb4d71f360";
    private static final UUID AUDIT_ID = UUID.fromString("5d2c1e0a-9b4f-4f6e-8a31-7c0b2d9e4f11");
    private static final Instant RECTIFIED_AT = Instant.parse("2026-11-18T12:00:00Z");
    private static final Set<String> VALID_DIMENSION_IDS = Set.of(
            "CORRECTNESS", "STYLE", "COMPLEXITY", "PERFORMANCE", "CUSTOM_CRITERIA");

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void globalPayloadUsesCompatibilityConstructorAndOmitsCriteriaAndRequiredMinimumsMet() {
        GradeRectifiedPayload withoutWaiver = new GradeRectifiedPayload(
                ATTEMPT_ID,
                2,
                new BigDecimal("70.00"),
                new BigDecimal("80.50"),
                AUDIT_ID,
                "Missing semicolon.",
                "teacher-1",
                RECTIFIED_AT,
                null);

        JsonNode actualWithoutWaiver = mapper.readTree(mapper.writeValueAsString(withoutWaiver));
        JsonNode expectedWithoutWaiver = mapper.readTree("""
                {
                  "attempt_id": "8832d775-8325-41bd-9088-dddb4d71f360",
                  "grade_revision": 2,
                  "previous_quality": 70.00,
                  "quality": 80.50,
                  "audit_id": "5d2c1e0a-9b4f-4f6e-8a31-7c0b2d9e4f11",
                  "reason": "Missing semicolon.",
                  "performed_by_user_id": "teacher-1",
                  "rectified_at": "2026-11-18T12:00:00Z"
                }
                """);
        assertThat(actualWithoutWaiver).isEqualTo(expectedWithoutWaiver);

        GradeRectifiedPayload withWaiver = new GradeRectifiedPayload(
                ATTEMPT_ID,
                2,
                new BigDecimal("70.00"),
                new BigDecimal("80.50"),
                AUDIT_ID,
                "Missing semicolon.",
                "teacher-1",
                RECTIFIED_AT,
                true);

        JsonNode actualWithWaiver = mapper.readTree(mapper.writeValueAsString(withWaiver));
        JsonNode expectedWithWaiver = mapper.readTree("""
                {
                  "attempt_id": "8832d775-8325-41bd-9088-dddb4d71f360",
                  "grade_revision": 2,
                  "previous_quality": 70.00,
                  "quality": 80.50,
                  "audit_id": "5d2c1e0a-9b4f-4f6e-8a31-7c0b2d9e4f11",
                  "reason": "Missing semicolon.",
                  "performed_by_user_id": "teacher-1",
                  "rectified_at": "2026-11-18T12:00:00Z",
                  "minimums_waived": true
                }
                """);
        assertThat(actualWithWaiver).isEqualTo(expectedWithWaiver);
    }

    @Test
    void domainAndPayloadCopyCriteriaDefensivelyAndPreserveGlobalNull() {
        GradeAdjustmentCriterion item = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.CRITERION, "crit-1", "Criterion 1",
                new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("80"), new BigDecimal("80"),
                null, null, false, true, "NON_DETERMINISTIC", null);
        List<GradeAdjustmentCriterion> mutableDomainList = new ArrayList<>();
        mutableDomainList.add(item);

        GradeAdjustment adjustment = new GradeAdjustment(
                AUDIT_ID, ATTEMPT_ID, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                "Adjusted", "teacher-1", RECTIFIED_AT, null, null,
                GradeAdjustmentOrigin.MANUAL, null, false, null, true, mutableDomainList);
        mutableDomainList.clear();

        assertThat(adjustment.criteria()).containsExactly(item);
        assertThatThrownBy(() -> adjustment.criteria().add(item)).isInstanceOf(UnsupportedOperationException.class);

        GradeAdjustment withNullCriteria = new GradeAdjustment(
                AUDIT_ID, ATTEMPT_ID, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                "Adjusted", "teacher-1", RECTIFIED_AT, null, null,
                GradeAdjustmentOrigin.MANUAL, null, false, null, false, null);
        assertThat(withNullCriteria.criteria()).isEmpty();
        assertThatThrownBy(() -> withNullCriteria.criteria().add(item))
                .isInstanceOf(UnsupportedOperationException.class);

        RectifiedCriterion wireItem = RectifiedCriterion.from(item);
        List<RectifiedCriterion> mutablePayloadList = new ArrayList<>();
        mutablePayloadList.add(wireItem);

        GradeRectifiedPayload payload = new GradeRectifiedPayload(
                ATTEMPT_ID, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                AUDIT_ID, "Adjusted", "teacher-1", RECTIFIED_AT, false, mutablePayloadList, null);
        mutablePayloadList.clear();

        assertThat(payload.criteria()).containsExactly(wireItem);
        assertThatThrownBy(() -> payload.criteria().add(wireItem)).isInstanceOf(UnsupportedOperationException.class);

        GradeRectifiedPayload globalPayload = new GradeRectifiedPayload(
                ATTEMPT_ID, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                AUDIT_ID, "Adjusted", "teacher-1", RECTIFIED_AT, null);
        assertThat(globalPayload.criteria()).isNull();
    }

    @Test
    void criterionRevisionSerializesSnakeCaseOmitsEditedAndCappedAndRespectsMotorInvariants() {
        GradeAdjustmentCriterion withMinimum = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.CRITERION,
                "req-2-edge-cases",
                "Requirement 2 edge cases",
                new BigDecimal("60.000000000000"),
                new BigDecimal("60.000000000000"),
                new BigDecimal("80.00"),
                new BigDecimal("48.000000000000"),
                new BigDecimal("60.00"),
                true,
                false,
                true,
                "NON_DETERMINISTIC",
                null);
        GradeAdjustmentCriterion withoutMinimum = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.CRITERION,
                "unit-tests",
                "Automated unit tests",
                new BigDecimal("40.000000000000"),
                new BigDecimal("40.000000000000"),
                new BigDecimal("50.00"),
                new BigDecimal("20.000000000000"),
                null,
                null,
                false,
                false,
                "DETERMINISTIC",
                null);

        GradeRectifiedPayload payload = new GradeRectifiedPayload(
                ATTEMPT_ID,
                2,
                new BigDecimal("55.00"),
                new BigDecimal("68.00"),
                AUDIT_ID,
                "Edge case handled.",
                "prof-42",
                RECTIFIED_AT,
                false,
                List.of(RectifiedCriterion.from(withMinimum), RectifiedCriterion.from(withoutMinimum)),
                true);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(payload));
        assertMotorInvariants(json, GradeAdjustmentKind.CRITERION);

        assertThat(json.get("required_minimums_met").booleanValue()).isTrue();
        assertThat(json.get("minimums_waived").booleanValue()).isFalse();

        JsonNode first = json.get("criteria").get(0);
        assertThat(fieldNames(first)).containsExactlyInAnyOrder(
                "kind", "criterion_id", "label", "weight", "effective_weight",
                "score", "contribution", "minimum", "minimum_met", "not_applicable", "source");
        assertThat(first.has("edited")).isFalse();
        assertThat(first.has("capped")).isFalse();
        assertThat(first.get("kind").stringValue()).isEqualTo("CRITERION");
        assertThat(first.get("weight").decimalValue()).isEqualByComparingTo("60.000000000000");
        assertThat(first.get("minimum").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(first.get("minimum_met").booleanValue()).isTrue();

        JsonNode second = json.get("criteria").get(1);
        assertThat(fieldNames(second)).containsExactlyInAnyOrder(
                "kind", "criterion_id", "label", "weight", "effective_weight",
                "score", "contribution", "not_applicable", "source");
        assertThat(second.has("minimum")).isFalse();
        assertThat(second.has("minimum_met")).isFalse();
        assertThat(second.has("capped")).isFalse();
        assertThat(second.has("edited")).isFalse();
    }

    @Test
    void dimensionRevisionSerializesCappedOmitsMinimumsAndRespectsMotorInvariants() {
        GradeAdjustmentCriterion correctness = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.DIMENSION,
                "CORRECTNESS",
                "Correctness",
                new BigDecimal("50.00"),
                new BigDecimal("50.00"),
                new BigDecimal("40.00"),
                new BigDecimal("20.00"),
                null,
                null,
                false,
                true,
                "NON_DETERMINISTIC",
                false);
        GradeAdjustmentCriterion style = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.DIMENSION,
                "STYLE",
                "Style",
                new BigDecimal("50.00"),
                new BigDecimal("50.00"),
                new BigDecimal("90.00"),
                BigDecimal.ZERO,
                null,
                null,
                false,
                false,
                "DETERMINISTIC",
                true);

        GradeRectifiedPayload payload = new GradeRectifiedPayload(
                ATTEMPT_ID,
                2,
                new BigDecimal("72.00"),
                new BigDecimal("20.00"),
                AUDIT_ID,
                "Correctness below threshold.",
                "prof-42",
                RECTIFIED_AT,
                false,
                List.of(RectifiedCriterion.from(correctness), RectifiedCriterion.from(style)),
                null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(payload));
        assertMotorInvariants(json, GradeAdjustmentKind.DIMENSION);

        assertThat(json.has("required_minimums_met")).isFalse();
        JsonNode first = json.get("criteria").get(0);
        assertThat(fieldNames(first)).containsExactlyInAnyOrder(
                "kind", "criterion_id", "label", "weight", "effective_weight",
                "score", "contribution", "not_applicable", "source", "capped");
        assertThat(first.get("kind").stringValue()).isEqualTo("DIMENSION");
        assertThat(first.get("capped").booleanValue()).isFalse();
        assertThat(first.has("minimum")).isFalse();
        assertThat(first.has("minimum_met")).isFalse();
        assertThat(first.has("edited")).isFalse();

        JsonNode second = json.get("criteria").get(1);
        assertThat(second.get("capped").booleanValue()).isTrue();
    }

    @Test
    void dimensionWireSourceMapsSandboxAndStaticToDeterministicAndPreservesNullAndCriterion() {
        GradeAdjustmentCriterion sandboxCorrectness = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.DIMENSION,
                "CORRECTNESS",
                "Correctness",
                new BigDecimal("40.00"),
                new BigDecimal("40.00"),
                new BigDecimal("85.00"),
                new BigDecimal("34.00"),
                null,
                null,
                false,
                false,
                "SANDBOX",
                false);
        GradeAdjustmentCriterion staticStyle = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.DIMENSION,
                "STYLE",
                "Style",
                new BigDecimal("30.00"),
                new BigDecimal("30.00"),
                new BigDecimal("90.00"),
                new BigDecimal("27.00"),
                null,
                null,
                false,
                false,
                "STATIC",
                false);
        GradeAdjustmentCriterion nullComplexity = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.DIMENSION,
                "COMPLEXITY",
                "Complexity",
                new BigDecimal("30.00"),
                new BigDecimal("30.00"),
                new BigDecimal("70.00"),
                new BigDecimal("21.00"),
                null,
                null,
                false,
                false,
                null,
                false);

        GradeRectifiedPayload dimensionPayload = new GradeRectifiedPayload(
                ATTEMPT_ID,
                2,
                new BigDecimal("70.00"),
                new BigDecimal("82.00"),
                AUDIT_ID,
                "Adjusted.",
                "prof-42",
                RECTIFIED_AT,
                false,
                List.of(
                        RectifiedCriterion.from(sandboxCorrectness),
                        RectifiedCriterion.from(staticStyle),
                        RectifiedCriterion.from(nullComplexity)),
                null);

        String dimensionRawJson = mapper.writeValueAsString(dimensionPayload);
        assertThat(dimensionRawJson).contains("\"source\":\"DETERMINISTIC\"");
        assertThat(dimensionRawJson).contains("\"source\":null");

        JsonNode dimensionJson = mapper.readTree(dimensionRawJson);
        assertMotorInvariants(dimensionJson, GradeAdjustmentKind.DIMENSION);

        JsonNode correctnessNode = dimensionJson.get("criteria").get(0);
        assertThat(fieldNames(correctnessNode)).containsExactlyInAnyOrder(
                "kind", "criterion_id", "label", "weight", "effective_weight",
                "score", "contribution", "not_applicable", "source", "capped");
        assertThat(correctnessNode.get("criterion_id").stringValue()).isEqualTo("CORRECTNESS");
        assertThat(correctnessNode.get("source").stringValue()).isEqualTo("DETERMINISTIC");

        JsonNode styleNode = dimensionJson.get("criteria").get(1);
        assertThat(styleNode.get("criterion_id").stringValue()).isEqualTo("STYLE");
        assertThat(styleNode.get("source").stringValue()).isEqualTo("DETERMINISTIC");

        JsonNode complexityNode = dimensionJson.get("criteria").get(2);
        assertThat(complexityNode.get("criterion_id").stringValue()).isEqualTo("COMPLEXITY");
        assertThat(complexityNode.has("source")).isTrue();
        assertThat(complexityNode.get("source").isNull()).isTrue();

        assertThat(sandboxCorrectness.source()).isEqualTo("SANDBOX");
        assertThat(staticStyle.source()).isEqualTo("STATIC");
        assertThat(nullComplexity.source()).isNull();

        GradeAdjustmentCriterion nonDeterministicCriterion = new GradeAdjustmentCriterion(
                GradeAdjustmentKind.CRITERION,
                "req-1",
                "Requirement 1",
                new BigDecimal("100.00"),
                new BigDecimal("100.00"),
                new BigDecimal("80.00"),
                new BigDecimal("80.00"),
                new BigDecimal("60.00"),
                true,
                false,
                true,
                "NON_DETERMINISTIC",
                null);

        GradeRectifiedPayload criterionPayload = new GradeRectifiedPayload(
                ATTEMPT_ID,
                2,
                new BigDecimal("70.00"),
                new BigDecimal("80.00"),
                AUDIT_ID,
                "Adjusted.",
                "prof-42",
                RECTIFIED_AT,
                false,
                List.of(RectifiedCriterion.from(nonDeterministicCriterion)),
                true);

        String criterionRawJson = mapper.writeValueAsString(criterionPayload);
        assertThat(criterionRawJson).contains("\"source\":\"NON_DETERMINISTIC\"");

        JsonNode criterionJson = mapper.readTree(criterionRawJson);
        assertMotorInvariants(criterionJson, GradeAdjustmentKind.CRITERION);
        JsonNode criterionNode = criterionJson.get("criteria").get(0);
        assertThat(fieldNames(criterionNode)).containsExactlyInAnyOrder(
                "kind", "criterion_id", "label", "weight", "effective_weight",
                "score", "contribution", "minimum", "minimum_met", "not_applicable", "source");
        assertThat(criterionNode.get("source").stringValue()).isEqualTo("NON_DETERMINISTIC");
        assertThat(nonDeterministicCriterion.source()).isEqualTo("NON_DETERMINISTIC");
    }

    private static void assertMotorInvariants(JsonNode payload, GradeAdjustmentKind expectedKind) {
        JsonNode criteria = payload.get("criteria");
        assertThat(criteria.isArray()).isTrue();
        assertThat(criteria.size()).isPositive();

        Set<String> seenIds = new HashSet<>();
        for (JsonNode entry : criteria) {
            assertThat(entry.get("kind").stringValue()).isEqualTo(expectedKind.name());
            String criterionId = entry.get("criterion_id").stringValue();
            assertThat(criterionId).isNotBlank().hasSizeLessThanOrEqualTo(100);
            assertThat(seenIds.add(criterionId)).isTrue();
            assertThat(entry.has("edited")).isFalse();

            assertPercentageRange(entry.get("weight").decimalValue());
            assertPercentageRange(entry.get("effective_weight").decimalValue());
            assertPercentageRange(entry.get("score").decimalValue());
            assertThat(entry.get("contribution").decimalValue()).isGreaterThanOrEqualTo(BigDecimal.ZERO);

            if (expectedKind == GradeAdjustmentKind.CRITERION) {
                assertThat(entry.has("capped")).isFalse();
                if (entry.has("minimum")) {
                    assertPercentageRange(entry.get("minimum").decimalValue());
                }
            } else {
                assertThat(VALID_DIMENSION_IDS).contains(criterionId);
                assertThat(entry.has("minimum")).isFalse();
                assertThat(entry.has("minimum_met")).isFalse();
            }
        }
    }

    private static void assertPercentageRange(BigDecimal value) {
        assertThat(value).isBetween(BigDecimal.ZERO, new BigDecimal("100"));
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.propertyNames().forEach(names::add);
        return names;
    }
}
