package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CriterionGradeMathTest {

    @Test
    void calculatesPromptExampleWeights60And40Scores75And50As65() {
        List<GradeAdjustmentCriterion> input = List.of(
                criterion("c1", "60", "60", "75", null, false, true),
                criterion("c2", "40", "40", "50", null, false, false));

        CriterionGradeMath.Result result = CriterionGradeMath.calculate(input);

        assertThat(result.quality()).isEqualByComparingTo("65.00");
        assertThat(result.requiredMinimumsMet()).isNull();
        assertThat(result.criteria()).hasSize(2);
        assertThat(result.criteria().get(0).contribution()).isEqualByComparingTo("45.00");
        assertThat(result.criteria().get(0).edited()).isTrue();
        assertThat(result.criteria().get(1).contribution()).isEqualByComparingTo("20.00");
        assertThat(result.criteria().get(1).edited()).isFalse();
        assertThat(result.quality()).isEqualByComparingTo(motorFormula(result.criteria()));
    }

    @Test
    void handlesBoundaryScoresZeroAndOneHundred() {
        List<GradeAdjustmentCriterion> zero = List.of(
                criterion("c1", "50", "50", "0", "10", false, true),
                criterion("c2", "50", "50", "0", null, false, false));
        List<GradeAdjustmentCriterion> full = List.of(
                criterion("c1", "50", "50", "100", "100", false, false),
                criterion("c2", "50", "50", "100", null, false, true));

        CriterionGradeMath.Result zeroResult = CriterionGradeMath.calculate(zero);
        CriterionGradeMath.Result fullResult = CriterionGradeMath.calculate(full);

        assertThat(zeroResult.quality()).isEqualByComparingTo("0.00");
        assertThat(zeroResult.requiredMinimumsMet()).isFalse();
        assertThat(zeroResult.criteria().get(0).minimumMet()).isFalse();
        assertThat(fullResult.quality()).isEqualByComparingTo("100.00");
        assertThat(fullResult.requiredMinimumsMet()).isTrue();
        assertThat(fullResult.criteria().get(0).minimumMet()).isTrue();
    }

    @Test
    void preservesTwelveDecimalWeightsAndTwoDecimalScoresWithoutIntermediateRounding() {
        // 33.333333333334 * 10.25 / 100 = 3.416666666666735
        // 33.333333333333 * 20.50 / 100 = 6.833333333333265
        // 33.333333333333 * 30.75 / 100 = 10.2499999999998975
        // Exact sum = 20.4999999999998975 -> HALF_UP(2) = 20.50
        List<GradeAdjustmentCriterion> input = List.of(
                criterion("c1", "20", "33.333333333334", "10.25", null, false, true),
                criterion("c2", "20", "33.333333333333", "20.50", null, false, false),
                criterion("c3", "20", "33.333333333333", "30.75", null, false, false));

        CriterionGradeMath.Result result = CriterionGradeMath.calculate(input);

        assertThat(result.quality()).isEqualByComparingTo("20.50");
        assertThat(result.criteria().get(0).contribution()).isEqualByComparingTo("3.416666666666735");
        assertThat(result.criteria().get(1).contribution()).isEqualByComparingTo("6.833333333333265");
        assertThat(result.criteria().get(2).contribution()).isEqualByComparingTo("10.2499999999998975");
        assertThat(result.criteria().get(0).effectiveWeight()).isEqualByComparingTo("33.333333333334");
        assertThat(result.criteria().get(0).weight()).isEqualByComparingTo("20");
        assertThat(result.quality()).isEqualByComparingTo(motorFormula(result.criteria()));
    }

    @Test
    void roundsHalfUpTiesOnceAtTheEndAndAvoidsIntermediateRoundingDrift() {
        // 50.00 * 10.01 / 100 = 5.005 (rounded early -> 5.01)
        // 50.00 * 10.01 / 100 = 5.005 (rounded early -> 5.01; early sum = 10.02)
        // Exact sum = 10.010 -> HALF_UP(2) = 10.01 (not 10.02)
        List<GradeAdjustmentCriterion> noDrift = List.of(
                criterion("c1", "50", "50", "10.01", null, false, true),
                criterion("c2", "50", "50", "10.01", null, false, false));

        CriterionGradeMath.Result noDriftResult = CriterionGradeMath.calculate(noDrift);
        assertThat(noDriftResult.quality()).isEqualByComparingTo("10.01");
        assertThat(noDriftResult.criteria().get(0).contribution()).isEqualByComparingTo("5.005");
        assertThat(noDriftResult.criteria().get(1).contribution()).isEqualByComparingTo("5.005");

        // Half-cent tie: 99.99 * 83.333333333334 / 100 + 0 * 16.666666666666 / 100
        // = 83.3250000000006666 -> HALF_UP(2) = 83.33
        List<GradeAdjustmentCriterion> halfUpTie = List.of(
                criterion("c1", "5", "83.333333333334", "99.99", null, false, true),
                criterion("c2", "1", "16.666666666666", "0", null, false, false));

        CriterionGradeMath.Result tieResult = CriterionGradeMath.calculate(halfUpTie);
        assertThat(tieResult.quality()).isEqualByComparingTo("83.33");
        assertThat(tieResult.quality()).isEqualByComparingTo(motorFormula(tieResult.criteria()));

        // Exact .005 tie: 50 * 0.01 / 100 + 50 * 0 / 100 = 0.005 -> 0.01
        List<GradeAdjustmentCriterion> exactHalfTie = List.of(
                criterion("c1", "50", "50", "0.01", null, false, true),
                criterion("c2", "50", "50", "0", null, false, false));
        assertThat(CriterionGradeMath.calculate(exactHalfTie).quality()).isEqualByComparingTo("0.01");
    }

    @Test
    void evaluatesMinimumsPassEqualFailNoneAndExcludesNotApplicable() {
        List<GradeAdjustmentCriterion> rows = List.of(
                criterion("pass", "30", "40", "80", "70", false, false),
                criterion("equal", "30", "40", "60", "60", false, true),
                criterion("fail", "20", "20", "49.99", "50", false, true),
                criterion("no_min", "0", "0", "10", null, false, false),
                criterion("na_low", "20", "0", "0", "90", true, false));

        CriterionGradeMath.Result result = CriterionGradeMath.calculate(rows);

        // 80*40/100 + 60*40/100 + 49.99*20/100 = 32 + 24 + 9.998 = 65.998 -> 66.00
        assertThat(result.quality()).isEqualByComparingTo("66.00");
        assertThat(result.requiredMinimumsMet()).isFalse();
        assertThat(result.criteria().get(0).minimumMet()).isTrue();
        assertThat(result.criteria().get(1).minimumMet()).isTrue();
        assertThat(result.criteria().get(2).minimumMet()).isFalse();
        assertThat(result.criteria().get(3).minimumMet()).isNull();
        assertThat(result.criteria().get(4).notApplicable()).isTrue();
        assertThat(result.criteria().get(4).contribution()).isEqualByComparingTo("0");
        assertThat(result.criteria().get(4).minimumMet()).isNull();
        assertThat(result.quality()).isEqualByComparingTo(motorFormula(result.criteria()));
    }

    @Test
    void excludesNotApplicableMinimumFailuresFromGlobalVerdictAndReturnsImmutableList() {
        List<GradeAdjustmentCriterion> rows = List.of(
                criterion("applicable", "70", "100", "75", "60", false, true),
                criterion("na_unmet", "30", "0", "0", "80", true, false));

        CriterionGradeMath.Result result = CriterionGradeMath.calculate(rows);

        assertThat(result.quality()).isEqualByComparingTo("75.00");
        assertThat(result.requiredMinimumsMet()).isTrue();
        assertThat(result.criteria().get(1).contribution()).isEqualByComparingTo("0");
        assertThat(result.criteria().get(1).minimumMet()).isNull();
        assertThatThrownBy(() -> result.criteria().add(rows.get(0)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static BigDecimal motorFormula(List<GradeAdjustmentCriterion> rows) {
        BigDecimal sum = BigDecimal.ZERO;
        for (GradeAdjustmentCriterion row : rows) {
            if (!row.notApplicable()) {
                sum = sum.add(row.score().multiply(row.effectiveWeight()).movePointLeft(2));
            }
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    private static GradeAdjustmentCriterion criterion(
            String id,
            String weight,
            String effectiveWeight,
            String score,
            String minimum,
            boolean notApplicable,
            boolean edited) {
        return new GradeAdjustmentCriterion(
                GradeAdjustmentKind.CRITERION,
                id,
                "Label " + id,
                new BigDecimal(weight),
                new BigDecimal(effectiveWeight),
                new BigDecimal(score),
                null,
                minimum == null ? null : new BigDecimal(minimum),
                null,
                notApplicable,
                edited,
                "NON_DETERMINISTIC",
                null);
    }
}
