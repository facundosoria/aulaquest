package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectifiedCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionDetailResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class LocalizedDeterministicCriteriaTest {
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final String CORRECTION_ID = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void appliesGradingPlanItemTextsToDeterministicCriteriaAndPreservesNonDeterministic() throws Exception {
        AttemptResultResponse base = resultWith(List.of(
                deterministic("unit_tests"),
                nonDeterministic("llm_clarity")));
        JsonNode gradingPlan = MAPPER.readTree("""
                {"items":[
                  {"item_id":"unit_tests","label":"Plan label",
                   "description":"Plan desc","scoring_guidance":"Plan guidance"},
                  {"item_id":"llm_clarity","label":"Ignored LLM label",
                   "description":"Ignored LLM desc","scoring_guidance":"Ignored LLM guidance"}]}
                """);

        AttemptResultResponse updated = LocalizedDeterministicCriteria.apply(base, detail(gradingPlan));

        AttemptCriterionResponse det = updated.criteria().get(0);
        assertThat(det.label()).isEqualTo("Plan label");
        assertThat(det.description()).isEqualTo("Plan desc");
        assertThat(det.scoringGuidance()).isEqualTo("Plan guidance");

        AttemptCriterionResponse nonDet = updated.criteria().get(1);
        assertThat(nonDet.label()).isEqualTo("LLM label");
        assertThat(nonDet.description()).isEqualTo("LLM desc");
        assertThat(nonDet.scoringGuidance()).isEqualTo("Criterio LLM guardado");
        assertThat(nonDet.feedbackLanguage()).isEqualTo("es");
    }

    @Test
    void fallsBackPerFieldToStoredTextsWhenGradingPlanOmitsFields() throws Exception {
        AttemptResultResponse base = resultWith(List.of(deterministic("unit_tests")));
        JsonNode gradingPlan = MAPPER.readTree("""
                {"items":[{"item_id":"unit_tests","label":"Plan label"}]}
                """);

        AttemptResultResponse updated = LocalizedDeterministicCriteria.apply(base, detail(gradingPlan));

        AttemptCriterionResponse criterion = updated.criteria().get(0);
        assertThat(criterion.label()).isEqualTo("Plan label");
        assertThat(criterion.description()).isEqualTo("Stored desc");
        assertThat(criterion.scoringGuidance()).isEqualTo("Stored det guidance");
    }

    @Test
    void preservesStoredTextsWhenGradingPlanIsEmptyOrAbsent() throws Exception {
        AttemptResultResponse base = resultWith(List.of(deterministic("unit_tests")));

        assertThat(LocalizedDeterministicCriteria.apply(base, null)).isSameAs(base);
        assertThat(LocalizedDeterministicCriteria.apply(base, detail(null))).isSameAs(base);
        assertThat(LocalizedDeterministicCriteria.apply(
                base, detail(MAPPER.readTree("{\"items\":[]}"))))
                .isSameAs(base);
    }

    @Test
    void hasDeterministicReflectsPresenceOfDeterministicCriteria() throws Exception {
        AttemptResultResponse nullCriteria = resultWith(null);
        AttemptResultResponse emptyCriteria = resultWith(List.of());
        AttemptResultResponse onlyNonDet = resultWith(List.of(nonDeterministic("llm_clarity")));
        AttemptResultResponse withDet = resultWith(List.of(
                nonDeterministic("llm_clarity"), deterministic("unit_tests")));

        assertThat(LocalizedDeterministicCriteria.hasDeterministic(nullCriteria)).isFalse();
        assertThat(LocalizedDeterministicCriteria.hasDeterministic(emptyCriteria)).isFalse();
        assertThat(LocalizedDeterministicCriteria.hasDeterministic(onlyNonDet)).isFalse();
        assertThat(LocalizedDeterministicCriteria.hasDeterministic(withDet)).isTrue();

        JsonNode gradingPlan = MAPPER.readTree("""
                {"items":[{"item_id":"llm_clarity","label":"Should not apply"}]}
                """);
        assertThat(LocalizedDeterministicCriteria.apply(onlyNonDet, detail(gradingPlan)))
                .isSameAs(onlyNonDet);
    }

    @Test
    void overlaysDeterministicRectificationCriteriaEvenWhenOriginalCriteriaAreEmptyOrNonDeterministic()
            throws Exception {
        AttemptRectifiedCriterionResponse revDet = new AttemptRectifiedCriterionResponse(
                "unit_tests", "Stored rev label", null, CriterionSource.DETERMINISTIC,
                new BigDecimal("60"), new BigDecimal("60"), false, new BigDecimal("50"), true,
                new BigDecimal("80"), new BigDecimal("48"), null, null, null, "CRITERION", null);
        AttemptRectifiedCriterionResponse revNonDet = new AttemptRectifiedCriterionResponse(
                "llm_clarity", "Stored LLM label", "Stored LLM desc", CriterionSource.NON_DETERMINISTIC,
                new BigDecimal("40"), new BigDecimal("40"), false, null, null,
                new BigDecimal("90"), new BigDecimal("36"), "LLM feedback", "LLM guidance", "es",
                "CRITERION", null);
        AttemptRectificationSummaryResponse summary = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("84.00"), Instant.parse("2026-10-20T10:00:00Z"),
                List.of(revDet, revNonDet), "APPLIED", Boolean.TRUE);
        AttemptResultResponse base = new AttemptResultResponse(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, 1,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, LocalDateTime.now(), LocalDateTime.now(),
                LocalDateTime.now(), 600L, new BigDecimal("84.00"), AcademicResultStatus.PASSED,
                null, null, null, null, null, null, null, null, null, CORRECTION_ID, null, null, summary,
                List.of(nonDeterministic("orig_only")), null, null, List.of(), List.of(), null, null, false,
                null, null, null, null, null);

        assertThat(LocalizedDeterministicCriteria.hasDeterministic(base)).isTrue();

        JsonNode gradingPlan = MAPPER.readTree("""
                {"items":[
                  {"item_id":"unit_tests","label":"Pruebas unitarias",
                   "description":"Verifica casos borde","scoring_guidance":"100% si pasan todos"},
                  {"item_id":"llm_clarity","label":"Ignored LLM label"}]}
                """);
        AttemptResultResponse updated = LocalizedDeterministicCriteria.apply(base, detail(gradingPlan));

        assertThat(updated.criteria()).hasSize(1);
        assertThat(updated.criteria().getFirst().label()).isEqualTo("LLM label");
        assertThat(updated.rectification().requiredMinimumsMet()).isTrue();

        AttemptRectifiedCriterionResponse updatedDet = updated.rectification().criteria().get(0);
        assertThat(updatedDet.label()).isEqualTo("Pruebas unitarias");
        assertThat(updatedDet.description()).isEqualTo("Verifica casos borde");
        assertThat(updatedDet.scoringGuidance()).isEqualTo("100% si pasan todos");
        assertThat(updatedDet.score()).isEqualByComparingTo("80");
        assertThat(updatedDet.contribution()).isEqualByComparingTo("48");
        assertThat(updatedDet.weight()).isEqualByComparingTo("60");
        assertThat(updatedDet.effectiveWeight()).isEqualByComparingTo("60");
        assertThat(updatedDet.minimum()).isEqualByComparingTo("50");
        assertThat(updatedDet.minimumMet()).isTrue();
        assertThat(updatedDet.kind()).isEqualTo("CRITERION");
        assertThat(updatedDet.capped()).isNull();

        AttemptRectifiedCriterionResponse updatedNonDet = updated.rectification().criteria().get(1);
        assertThat(updatedNonDet.label()).isEqualTo("Stored LLM label");
        assertThat(updatedNonDet.description()).isEqualTo("Stored LLM desc");
        assertThat(updatedNonDet.scoringGuidance()).isEqualTo("LLM guidance");
        assertThat(updatedNonDet.feedbackLanguage()).isEqualTo("es");
    }

    private static AttemptCriterionResponse deterministic(String id) {
        return new AttemptCriterionResponse(id, "Stored label", "Stored desc",
                CriterionSource.DETERMINISTIC, new BigDecimal("50"), new BigDecimal("50"),
                false, null, null, new BigDecimal("90"), new BigDecimal("45"),
                "Stored det feedback", "Stored det guidance", null);
    }

    private static AttemptCriterionResponse nonDeterministic(String id) {
        return new AttemptCriterionResponse(id, "LLM label", "LLM desc",
                CriterionSource.NON_DETERMINISTIC, new BigDecimal("50"), new BigDecimal("50"),
                false, null, null, new BigDecimal("80"), new BigDecimal("40"),
                "Texto LLM", "Criterio LLM guardado", "es");
    }

    private static AttemptResultResponse resultWith(List<AttemptCriterionResponse> criteria) {
        return new AttemptResultResponse(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, 1,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, LocalDateTime.now(), LocalDateTime.now(),
                LocalDateTime.now(), 600L, new BigDecimal("85.00"), AcademicResultStatus.PASSED,
                null, null, null, null, null, null, null, null, null, CORRECTION_ID, null, null, null,
                criteria, null, null, List.of(), List.of(), null, null, false, null, null, null, null, null);
    }

    private static PracticalCorrectionDetailResponse detail(JsonNode gradingPlan) {
        return new PracticalCorrectionDetailResponse(
                CORRECTION_ID, ATTEMPT_ID.toString(), "COMPLETED", "PASSED", new BigDecimal("90"), null,
                List.of("ok"), List.of(), MAPPER.createArrayNode(), MAPPER.createObjectNode(),
                "abc123", Instant.parse("2026-09-25T10:00:00Z"), gradingPlan);
    }
}
