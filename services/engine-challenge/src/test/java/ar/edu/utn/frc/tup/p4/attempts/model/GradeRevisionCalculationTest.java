package ar.edu.utn.frc.tup.p4.attempts.model;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link GradeRevisionCalculation}. */
@SuppressWarnings("PMD.CommentSize")
class GradeRevisionCalculationTest {

    @Test
    void calculatesCriterionQualityFromEffectiveWeightsWithoutIntermediateRounding() {
        List<AttemptGradeRevisionCriterionEntity> rows = List.of(
                criterion("c1", "60", "60", "75.00", "45.00", null, false),
                criterion("c2", "40", "40", "50.00", "20.00", null, false));

        GradeRevisionCalculation.Calculation result = GradeRevisionCalculation.calculate(rows);

        assertThat(result.quality()).isEqualByComparingTo("65.00");
        assertThat(result.requiredMinimumsMet()).isNull();
        assertThat(result.dimensions()).isFalse();
        assertThat(result.shares()).extracting(ExperienceBreakdown.CriterionShare::criterionId)
                .containsExactly("c1", "c2");
        assertThat(result.shares().get(0).contribution()).isEqualByComparingTo("45.00");
        assertThat(result.shares().get(1).contribution()).isEqualByComparingTo("20.00");
    }

    @Test
    void roundsCriterionQualityOnceHalfUpInsteadOfPerRow() {
        List<AttemptGradeRevisionCriterionEntity> rows = List.of(
                criterion("c1", "50", "50", "33.35", "16.68", null, false),
                criterion("c2", "50", "50", "33.35", "16.68", null, false));

        GradeRevisionCalculation.Calculation result = GradeRevisionCalculation.calculate(rows);

        assertThat(result.quality()).isEqualByComparingTo("33.35");
    }

    @Test
    void fallsBackToConfiguredWeightWhenEffectiveWeightIsNullAndExcludesNotApplicable() {
        List<AttemptGradeRevisionCriterionEntity> rows = List.of(
                criterion("c1", "60", null, "75.00", "45.00", "60.00", false),
                criterion("c2", "40", null, "0.00", "0.00", "50.00", true));

        GradeRevisionCalculation.Calculation result = GradeRevisionCalculation.calculate(rows);

        assertThat(result.quality()).isEqualByComparingTo("45.00");
        assertThat(result.requiredMinimumsMet()).isTrue();
        assertThat(result.shares().get(0).contribution()).isEqualByComparingTo("45.00");
        assertThat(result.shares().get(1).contribution()).isEqualByComparingTo("0");
    }

    @Test
    void calculatesMinimumsFromApplicableCriteriaWithoutSourceFlag() {
        List<AttemptGradeRevisionCriterionEntity> failingRows = List.of(
                criterion("c1", "60", "60", "80.00", "48.00", "60.00", false),
                criterion("c2", "40", "40", "49.99", "19.996", "50.00", false));
        List<AttemptGradeRevisionCriterionEntity> passingRows = List.of(
                criterion("c1", "60", "60", "60.00", "36.00", "60.00", false),
                criterion("c2", "40", "40", "50.00", "20.00", "50.00", false));
        List<AttemptGradeRevisionCriterionEntity> noMinimumRows = List.of(
                criterion("c1", "60", "60", "80.00", "48.00", null, false),
                criterion("c2", "40", "40", "49.99", "19.996", "50.00", true));

        assertThat(GradeRevisionCalculation.calculate(failingRows).requiredMinimumsMet()).isFalse();
        assertThat(GradeRevisionCalculation.calculate(passingRows).requiredMinimumsMet()).isTrue();
        assertThat(GradeRevisionCalculation.calculate(noMinimumRows).requiredMinimumsMet()).isNull();
    }

    @Test
    void calculatesDimensionQualityFromSentContributionsAndIgnoresMinimums() {
        List<AttemptGradeRevisionCriterionEntity> rows = List.of(
                dimension("CORRECTNESS", "80", "49.00", "39.2", false, Boolean.FALSE),
                dimension("STYLE", "20", "100.00", "0", false, Boolean.TRUE),
                dimension("PERFORMANCE", "0", "0.00", "0", true, null));

        GradeRevisionCalculation.Calculation result = GradeRevisionCalculation.calculate(rows);

        assertThat(result.quality()).isEqualByComparingTo("39.20");
        assertThat(result.requiredMinimumsMet()).isNull();
        assertThat(result.dimensions()).isTrue();
        assertThat(result.shares()).hasSize(3);
        assertThat(result.shares().get(0).contribution()).isEqualByComparingTo("39.2");
        assertThat(result.shares().get(1).contribution()).isEqualByComparingTo("0");
        assertThat(result.shares().get(2).contribution()).isEqualByComparingTo("0");
    }

    @Test
    void dimensionUsesExactSentContributionEvenWhenMarkedNotApplicable() {
        List<AttemptGradeRevisionCriterionEntity> rows = List.of(
                dimension("CORRECTNESS", "80", "50.00", "40.00", false, Boolean.FALSE),
                dimension("CUSTOM_CRITERIA", "20", "75.00", "15.00", true, Boolean.FALSE));

        GradeRevisionCalculation.Calculation result = GradeRevisionCalculation.calculate(rows);

        assertThat(result.quality()).isEqualByComparingTo("55.00");
        assertThat(result.shares()).extracting(ExperienceBreakdown.CriterionShare::contribution)
                .containsExactly(new BigDecimal("40.00"), new BigDecimal("15.00"));
    }

    private static AttemptGradeRevisionCriterionEntity criterion(String id, String weight, String effectiveWeight,
            String score, String contribution, String minimum, boolean notApplicable) {
        return AttemptGradeRevisionCriterionEntity.builder()
                .criterionId(id)
                .kind("CRITERION")
                .weight(new BigDecimal(weight))
                .effectiveWeight(effectiveWeight == null ? null : new BigDecimal(effectiveWeight))
                .score(new BigDecimal(score))
                .contribution(new BigDecimal(contribution))
                .minimum(minimum == null ? null : new BigDecimal(minimum))
                .notApplicable(notApplicable)
                .build();
    }

    private static AttemptGradeRevisionCriterionEntity dimension(String id, String weight, String score,
            String contribution, boolean notApplicable, Boolean capped) {
        return AttemptGradeRevisionCriterionEntity.builder()
                .criterionId(id)
                .kind("DIMENSION")
                .weight(new BigDecimal(weight))
                .effectiveWeight(new BigDecimal(weight))
                .score(new BigDecimal(score))
                .contribution(new BigDecimal(contribution))
                .notApplicable(notApplicable)
                .capped(capped)
                .build();
    }
}
