package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.engine.aggregation.AggregationOutcome;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionScore;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DimensionGradeMathTest {

    @Test
    void computesUncappedCappedAndBoundaryTransitionsAroundThreshold50() {
        EvaluationProfile profile = profile(50, 80, 20, 0, 0, 0);

        // 60 / 100 -> 68.00, no cap
        CriterionGradeMath.Result above = DimensionGradeMath.calculate(List.of(
                dim(DimensionType.CORRECTNESS, "80", "60", false, true, "SANDBOX"),
                dim(DimensionType.STYLE, "20", "100", false, false, "STATIC")), profile);
        assertThat(above.quality()).isEqualByComparingTo("68.00");
        assertThat(above.requiredMinimumsMet()).isNull();
        assertThat(above.criteria().get(0).contribution()).isEqualByComparingTo("48.00");
        assertThat(above.criteria().get(0).capped()).isFalse();
        assertThat(above.criteria().get(1).contribution()).isEqualByComparingTo("20.00");
        assertThat(above.criteria().get(1).capped()).isFalse();

        // Transition down: 49 / 100 -> 39.20, STYLE 0.00 capped=true
        CriterionGradeMath.Result capped = DimensionGradeMath.calculate(List.of(
                dim(DimensionType.CORRECTNESS, "80", "49", false, true, "SANDBOX"),
                dim(DimensionType.STYLE, "20", "100", false, false, "STATIC")), profile);
        assertThat(capped.quality()).isEqualByComparingTo("39.20");
        assertThat(capped.requiredMinimumsMet()).isNull();
        assertThat(capped.criteria().get(0).contribution()).isEqualByComparingTo("39.20");
        assertThat(capped.criteria().get(0).capped()).isFalse();
        assertThat(capped.criteria().get(1).contribution()).isEqualByComparingTo("0.00");
        assertThat(capped.criteria().get(1).capped()).isTrue();

        // Transition up to exact threshold: 50 / 100 -> 60.00, no cap
        CriterionGradeMath.Result boundary = DimensionGradeMath.calculate(List.of(
                dim(DimensionType.CORRECTNESS, "80", "50", false, true, "SANDBOX"),
                dim(DimensionType.STYLE, "20", "100", false, false, "STATIC")), profile);
        assertThat(boundary.quality()).isEqualByComparingTo("60.00");
        assertThat(boundary.criteria().get(0).contribution()).isEqualByComparingTo("40.00");
        assertThat(boundary.criteria().get(0).capped()).isFalse();
        assertThat(boundary.criteria().get(1).contribution()).isEqualByComparingTo("20.00");
        assertThat(boundary.criteria().get(1).capped()).isFalse();
    }

    @Test
    void renormalizesWeightsWhenDimensionIsNotApplicableAndMatchesQualityAggregator() {
        EvaluationProfile profile = profile(50, 50, 20, 30, 0, 0);
        List<GradeAdjustmentCriterion> input = List.of(
                dim(DimensionType.CORRECTNESS, "50", "80", false, true, "SANDBOX"),
                dim(DimensionType.STYLE, "20", "90", false, false, "STATIC"),
                dim(DimensionType.COMPLEXITY, "30", "0", true, false, "STATIC"));

        CriterionGradeMath.Result result = DimensionGradeMath.calculate(input, profile);

        AggregationOutcome expected = new QualityAggregator().aggregate(List.of(
                DimensionScore.builder().dimensionType(DimensionType.CORRECTNESS).source(EvaluationSource.SANDBOX)
                        .state(DimensionState.COMPLETED).subScore(new BigDecimal("80")).build(),
                DimensionScore.builder().dimensionType(DimensionType.STYLE).source(EvaluationSource.STATIC)
                        .state(DimensionState.COMPLETED).subScore(new BigDecimal("90")).build(),
                DimensionScore.builder().dimensionType(DimensionType.COMPLEXITY).source(EvaluationSource.STATIC)
                        .state(DimensionState.NOT_APPLICABLE).subScore(null).build()),
                profile);

        assertThat(result.quality()).isEqualByComparingTo(expected.getQuality());
        // 50/(50+20) = 71.43%, 20/(50+20) = 28.57%
        assertThat(result.criteria().get(0).weight()).isEqualByComparingTo("50");
        assertThat(result.criteria().get(0).effectiveWeight()).isEqualByComparingTo("71.43");
        assertThat(result.criteria().get(1).effectiveWeight()).isEqualByComparingTo("28.57");
        assertThat(result.criteria().get(2).effectiveWeight()).isEqualByComparingTo("0.00");
        assertThat(result.criteria().get(2).contribution()).isEqualByComparingTo("0");
        assertThat(result.criteria().get(2).capped()).isFalse();
        assertThat(result.criteria().get(2).notApplicable()).isTrue();
    }

    @Test
    void apportionsLargestRemainderSoContributionsSumToQualityIncludingCustomCriteria() {
        EvaluationProfile profile = profile(0, 33, 33, 0, 0, 34);
        // 33/100 * 100 + 33/100 * 100 + 34/100 * 100 = 100.00
        // With scores 100, 100, 100 -> contributions sum to 100.00
        // With scores 10, 20, 31 and equal weights 20, 20, 20 (60 total) -> 33.33% each
        EvaluationProfile thirdsProfile = profile(0, 20, 20, 0, 0, 20);
        List<GradeAdjustmentCriterion> input = List.of(
                dim(DimensionType.CORRECTNESS, "20", "10", false, false, "SANDBOX"),
                dim(DimensionType.STYLE, "20", "20", false, true, "STATIC"),
                dim(DimensionType.CUSTOM_CRITERIA, "20", "31", false, true, "STATIC"));

        CriterionGradeMath.Result result = DimensionGradeMath.calculate(input, thirdsProfile);
        AggregationOutcome expected = new QualityAggregator().aggregate(List.of(
                DimensionScore.builder().dimensionType(DimensionType.CORRECTNESS).source(EvaluationSource.SANDBOX)
                        .state(DimensionState.COMPLETED).subScore(new BigDecimal("10")).build(),
                DimensionScore.builder().dimensionType(DimensionType.STYLE).source(EvaluationSource.STATIC)
                        .state(DimensionState.COMPLETED).subScore(new BigDecimal("20")).build(),
                DimensionScore.builder().dimensionType(DimensionType.CUSTOM_CRITERIA).source(EvaluationSource.STATIC)
                        .state(DimensionState.COMPLETED).subScore(new BigDecimal("31")).build()),
                thirdsProfile);

        assertThat(result.quality()).isEqualByComparingTo("20.33");
        assertThat(result.quality()).isEqualByComparingTo(expected.getQuality());
        BigDecimal contributionSum = result.criteria().stream()
                .map(GradeAdjustmentCriterion::contribution)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(contributionSum).isEqualByComparingTo(result.quality());
        for (int i = 0; i < 3; i++) {
            assertThat(result.criteria().get(i).contribution())
                    .isEqualByComparingTo(expected.getDimensionResults().get(i).getContribution());
            assertThat(result.criteria().get(i).minimum()).isNull();
            assertThat(result.criteria().get(i).minimumMet()).isNull();
        }
        assertThat(result.criteria().get(2).criterionId()).isEqualTo("CUSTOM_CRITERIA");
        assertThat(result.requiredMinimumsMet()).isNull();
    }

    @Test
    void rejectsApplicableDimensionWithNullScore() {
        EvaluationProfile profile = profile(50, 100, 0, 0, 0, 0);
        List<GradeAdjustmentCriterion> invalid = List.of(
                new GradeAdjustmentCriterion(GradeAdjustmentKind.DIMENSION, "CORRECTNESS", null,
                        new BigDecimal("100"), new BigDecimal("100"), null, null, null, null,
                        false, true, "SANDBOX", false));

        assertThatThrownBy(() -> DimensionGradeMath.calculate(invalid, profile))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static EvaluationProfile profile(
            int threshold,
            int correctness,
            int style,
            int complexity,
            int performance,
            int customCriteria) {
        return EvaluationProfile.builder()
                .id("test-profile")
                .version(1)
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21")
                .correctnessThreshold(BigDecimal.valueOf(threshold))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(correctness))
                .weight(DimensionType.STYLE, BigDecimal.valueOf(style))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(complexity))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(performance))
                .weight(DimensionType.CUSTOM_CRITERIA, BigDecimal.valueOf(customCriteria))
                .build();
    }

    private static GradeAdjustmentCriterion dim(
            DimensionType type,
            String weight,
            String score,
            boolean notApplicable,
            boolean edited,
            String source) {
        return new GradeAdjustmentCriterion(
                GradeAdjustmentKind.DIMENSION,
                type.name(),
                null,
                new BigDecimal(weight),
                new BigDecimal(weight),
                new BigDecimal(score),
                null,
                null,
                null,
                notApplicable,
                edited,
                source,
                false);
    }
}
