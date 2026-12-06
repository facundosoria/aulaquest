package ar.edu.utn.frc.tup.p4.attempts.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Weighted calculation of the practical rubric breakdown. */
class CriterionScoreTest {

    @Test
    void weightsTheSampleRubricOnce() {
        CriterionScore functional = new CriterionScore("functional_correctness", "Funciona",
                new BigDecimal("70.00"), new BigDecimal("90"));
        CriterionScore quality = new CriterionScore("code_quality", "Calidad",
                new BigDecimal("30.00"), new BigDecimal("65"));

        assertThat(functional.contribution()).isEqualByComparingTo("63");
        assertThat(quality.contribution()).isEqualByComparingTo("19.5");
        assertThat(CriterionScore.weightedScore(List.of(functional, quality))).isEqualTo(new BigDecimal("82.50"));
    }

    @Test
    void scoresASingleFullWeightCriterionWithScaleTwo() {
        CriterionScore only = criterion("only_criterion", "100", "77");

        assertThat(only.contribution()).isEqualByComparingTo("77");
        assertThat(CriterionScore.weightedScore(List.of(only))).isEqualTo(new BigDecimal("77.00"));
    }

    @Test
    void roundsOnlyTheSumInsteadOfEachContribution() {
        CriterionScore first = criterion("first", "50", "33.33");
        CriterionScore second = criterion("second", "50", "33.33");

        assertThat(first.contribution()).isEqualByComparingTo("16.665");
        assertThat(second.contribution()).isEqualByComparingTo("16.665");
        // Rounding each contribution would give 16.67 + 16.67 = 33.34.
        assertThat(CriterionScore.weightedScore(List.of(first, second))).isEqualTo(new BigDecimal("33.33"));
    }

    @Test
    void keepsFullPrecisionOfWeightAndScore() {
        CriterionScore first = criterion("first", "33.333333", "66.666667");
        CriterionScore second = criterion("second", "33.333333", "66.666667");
        CriterionScore third = criterion("third", "33.333334", "66.666667");

        assertThat(first.contribution().toPlainString()).isEqualTo("22.22222211111111");
        assertThat(third.contribution().toPlainString()).isEqualTo("22.22222277777778");
        assertThat(CriterionScore.weightedScore(List.of(first, second, third))).isEqualTo(new BigDecimal("66.67"));
    }

    @Test
    void acceptsBoundaryIdentifiersLabelAndScores() {
        String maxIdentifier = "c".repeat(100);
        String maxLabel = "l".repeat(255);
        CriterionScore lowest = new CriterionScore(maxIdentifier, maxLabel, new BigDecimal("100"), new BigDecimal("0"));
        CriterionScore highest = criterion("highest", "100", "100");

        assertThat(lowest.criterionId()).hasSize(100);
        assertThat(lowest.label()).hasSize(255);
        assertThat(CriterionScore.weightedScore(List.of(lowest))).isEqualTo(new BigDecimal("0.00"));
        assertThat(CriterionScore.weightedScore(List.of(highest))).isEqualTo(new BigDecimal("100.00"));
    }

    @Test
    void rejectsInvalidIndividualValues() {
        assertThatThrownBy(() -> criterion(null, "100", "50")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> criterion("   ", "100", "50")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> criterion("c".repeat(101), "100", "50")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CriterionScore("id", "l".repeat(256), new BigDecimal("100"), new BigDecimal("50")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CriterionScore("id", null, null, new BigDecimal("50")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CriterionScore("id", null, new BigDecimal("0"), new BigDecimal("50")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CriterionScore("id", null, new BigDecimal("-1"), new BigDecimal("50")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> criterion("id", "100", "-1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> criterion("id", "100", "100.01")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CriterionScore("id", null, new BigDecimal("100"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsRubricsThatDoNotSumToOneHundred() {
        List<CriterionScore> below = List.of(criterion("a", "70", "50"), criterion("b", "29.99", "50"));
        List<CriterionScore> above = List.of(criterion("a", "70", "50"), criterion("b", "30.01", "50"));

        assertThatThrownBy(() -> CriterionScore.weightedScore(below)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CriterionScore.weightedScore(above)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsEmptyNullAndDuplicateRubrics() {
        List<CriterionScore> withNullElement = Arrays.asList(criterion("a", "50", "50"), null);
        List<CriterionScore> duplicated = List.of(criterion("same", "50", "50"), criterion("same", "50", "40"));

        assertThatThrownBy(() -> CriterionScore.weightedScore(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CriterionScore.weightedScore(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CriterionScore.weightedScore(withNullElement)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CriterionScore.weightedScore(duplicated)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void appliesTheEffectiveWeightPublishedAfterRedistribution() {
        CriterionScore notApplicable = detailed("manual_review", "20", "0", "0", true, null);
        CriterionScore scaled = detailed("functional_correctness", "80", "90", "100", false, null);

        assertThat(notApplicable.appliedWeight()).isEqualByComparingTo("0");
        assertThat(notApplicable.contribution()).isEqualByComparingTo("0");
        assertThat(scaled.appliedWeight()).isEqualByComparingTo("100");
        assertThat(CriterionScore.weightedScore(List.of(notApplicable, scaled))).isEqualTo(new BigDecimal("90.00"));
    }

    @Test
    void anExcludedCriterionCarriesNoWeightWhenTheCorrectionOmitsItsEffectiveWeight() {
        CriterionScore notApplicable = new CriterionScore("manual_review", "Revision", new BigDecimal("20"),
                new BigDecimal("0"), null, null, null, true, null, null, null, null, null);
        CriterionScore scaled = detailed("functional_correctness", "80", "90", "100", false, null);

        assertThat(notApplicable.appliedWeight()).isEqualByComparingTo("0");
        assertThat(CriterionScore.weightedScore(List.of(notApplicable, scaled))).isEqualTo(new BigDecimal("90.00"));
    }

    @Test
    void aCriterionWithoutAMinimumCannotReportWhetherItMetIt() {
        CriterionScore withoutMinimum = new CriterionScore("functional_correctness", "Funciona",
                new BigDecimal("100"), new BigDecimal("90"), "Pruebas", null, null, false, null, true, null,
                null, null);

        assertThat(withoutMinimum.minimumMet()).isNull();
    }

    @Test
    void rejectsInvalidEffectiveWeightsAndMinimums() {
        assertThatThrownBy(() -> detailed("id", "100", "50", "100.01", false, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> detailed("id", "100", "50", "-0.01", false, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CriterionScore("id", null, new BigDecimal("100"), new BigDecimal("50"),
                null, null, null, false, new BigDecimal("101"), true, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static CriterionScore detailed(String criterionId, String weight, String score, String effectiveWeight,
            boolean notApplicable, BigDecimal minimum) {
        return new CriterionScore(criterionId, null, new BigDecimal(weight), new BigDecimal(score), null, null,
                new BigDecimal(effectiveWeight), notApplicable, minimum, minimum == null ? null : true, null,
                null, null);
    }

    private static CriterionScore criterion(String criterionId, String weight, String score) {
        return new CriterionScore(criterionId, null, new BigDecimal(weight), new BigDecimal(score));
    }
}
