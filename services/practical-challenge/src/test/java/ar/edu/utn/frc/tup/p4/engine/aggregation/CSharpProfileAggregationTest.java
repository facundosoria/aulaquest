package ar.edu.utn.frc.tup.p4.engine.aggregation;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionScore;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.profile.CSharpEvaluationPreset;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The suggested C# rubric weighs correctness dominantly and complexity and style with lower weights; the
 * performance dimension does not apply, so the other three are renormalized and C# still reaches 100.
 */
class CSharpProfileAggregationTest {

    private final QualityAggregator aggregator = new QualityAggregator();

    @Test
    void aggregatesCorrectnessComplexityAndStyleWithTheCSharpWeights() {
        AggregationOutcome outcome = aggregate(
                score(DimensionType.CORRECTNESS, DimensionState.COMPLETED, 80),
                score(DimensionType.PERFORMANCE, DimensionState.NOT_APPLICABLE, null),
                score(DimensionType.COMPLEXITY, DimensionState.COMPLETED, 90),
                score(DimensionType.STYLE, DimensionState.COMPLETED, 70));

        assertThat(outcome.getQuality()).isEqualByComparingTo(BigDecimal.valueOf(80));
        assertThat(outcome.isCorrectnessCapped()).isFalse();
        assertThat(outcome.getDimensionResults()).extracting(result -> result.getWeight().toPlainString())
                .containsExactly("60.00", "0.00", "20.00", "20.00");
        assertThat(outcome.getDimensionResults().get(0).getContribution())
                .isEqualByComparingTo(BigDecimal.valueOf(48));
        assertThat(outcome.getDimensionResults().get(1).getContribution()).isNull();
        assertThat(outcome.getDimensionResults().get(2).getContribution())
                .isEqualByComparingTo(BigDecimal.valueOf(18));
        assertThat(outcome.getDimensionResults().get(3).getContribution())
                .isEqualByComparingTo(BigDecimal.valueOf(14));
    }

    @Test
    void aPerfectCSharpSolutionStillScoresOneHundred() {
        AggregationOutcome outcome = aggregate(
                score(DimensionType.CORRECTNESS, DimensionState.COMPLETED, 100),
                score(DimensionType.PERFORMANCE, DimensionState.NOT_APPLICABLE, null),
                score(DimensionType.COMPLEXITY, DimensionState.COMPLETED, 100),
                score(DimensionType.STYLE, DimensionState.COMPLETED, 100));

        assertThat(outcome.getQuality()).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    @Test
    void correctnessBelowTheThresholdCapsComplexityAndStyle() {
        AggregationOutcome outcome = aggregate(
                score(DimensionType.CORRECTNESS, DimensionState.COMPLETED, 40),
                score(DimensionType.PERFORMANCE, DimensionState.NOT_APPLICABLE, null),
                score(DimensionType.COMPLEXITY, DimensionState.COMPLETED, 100),
                score(DimensionType.STYLE, DimensionState.COMPLETED, 100));

        assertThat(outcome.isCorrectnessCapped()).isTrue();
        assertThat(outcome.getQuality()).isEqualByComparingTo(BigDecimal.valueOf(24));
        assertThat(outcome.getDimensionResults().get(2).getContribution())
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(outcome.getDimensionResults().get(3).getContribution())
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    private AggregationOutcome aggregate(DimensionScore... scores) {
        return aggregator.aggregate(List.of(scores), CSharpEvaluationPreset.suggested());
    }

    private static DimensionScore score(DimensionType dimension, DimensionState state, Integer value) {
        return DimensionScore.builder()
                .dimensionType(dimension)
                .source(dimension == DimensionType.CORRECTNESS ? EvaluationSource.SANDBOX : EvaluationSource.STATIC)
                .state(state)
                .subScore(value == null ? null : BigDecimal.valueOf(value))
                .build();
    }
}
