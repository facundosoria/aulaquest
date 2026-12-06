package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class DimensionReasonTest {

    @Test
    void aCompletedDimensionOnlyExplainsItselfWhenItsWeightIsZero() {
        assertThat(DimensionReason.forEvaluation(DimensionState.COMPLETED, DimensionType.STYLE,
                BigDecimal.ZERO, null)).isEqualTo(DimensionReason.WEIGHT_ZERO);
        assertThat(DimensionReason.forEvaluation(DimensionState.COMPLETED, DimensionType.STYLE,
                BigDecimal.TEN, null)).isNull();
        assertThat(DimensionReason.forStored(DimensionState.COMPLETED, DimensionType.STYLE, 0.0, false, true))
                .isEqualTo(DimensionReason.WEIGHT_ZERO);
        assertThat(DimensionReason.forStored(DimensionState.COMPLETED, DimensionType.STYLE, 20.0, false, true))
                .isNull();
    }

    @Test
    void aStaticDimensionWithoutAReportSaysTheLanguageHasNoAnalyzer() {
        assertThat(DimensionReason.forEvaluation(DimensionState.NOT_APPLICABLE, DimensionType.COMPLEXITY,
                BigDecimal.ZERO, null)).isEqualTo(DimensionReason.NO_STATIC_ANALYZER);
        assertThat(DimensionReason.forStored(DimensionState.NOT_APPLICABLE, DimensionType.STYLE, 0.0,
                false, false)).isEqualTo(DimensionReason.NO_STATIC_ANALYZER);
    }

    @Test
    void anAnalyzerThatCouldNotRunIsUnavailableEvenWhenItAlsoFlagsAParseFailure() {
        var unavailableOnly = StaticAnalysisReport.builder().unavailableReason("grammar").build();
        var both = StaticAnalysisReport.builder().parseFailure(true).unavailableReason("grammar").build();

        assertThat(DimensionReason.forEvaluation(DimensionState.NOT_APPLICABLE, DimensionType.COMPLEXITY,
                BigDecimal.ZERO, unavailableOnly)).isEqualTo(DimensionReason.STATIC_ANALYSIS_UNAVAILABLE);
        assertThat(DimensionReason.forEvaluation(DimensionState.NOT_APPLICABLE, DimensionType.COMPLEXITY,
                BigDecimal.ZERO, both)).isEqualTo(DimensionReason.STATIC_ANALYSIS_UNAVAILABLE);
        // A parse failure never makes a dimension not applicable, so a stored one is the unavailable analysis
        // whatever the flag of the correction says, and the two static rows of a correction agree.
        assertThat(DimensionReason.forStored(DimensionState.NOT_APPLICABLE, DimensionType.COMPLEXITY, 0.0,
                true, true)).isEqualTo(DimensionReason.STATIC_ANALYSIS_UNAVAILABLE);
        assertThat(DimensionReason.forStored(DimensionState.NOT_APPLICABLE, DimensionType.STYLE, 0.0,
                true, true)).isEqualTo(DimensionReason.STATIC_ANALYSIS_UNAVAILABLE);
    }

    @Test
    void aSourceThatCouldNotBeParsedIsExplainedWhetherOrNotTheDimensionStillHasAScore() {
        var parseFailure = StaticAnalysisReport.builder().parseFailure(true).build();

        assertThat(DimensionReason.forEvaluation(DimensionState.COMPLETED, DimensionType.COMPLEXITY,
                BigDecimal.TEN, parseFailure)).isEqualTo(DimensionReason.PARSE_FAILURE);
        assertThat(DimensionReason.forEvaluation(DimensionState.COMPLETED, DimensionType.STYLE,
                BigDecimal.ZERO, parseFailure)).isEqualTo(DimensionReason.PARSE_FAILURE);
        assertThat(DimensionReason.forStored(DimensionState.COMPLETED, DimensionType.STYLE, 20.0,
                true, true)).isEqualTo(DimensionReason.PARSE_FAILURE);
        assertThat(DimensionReason.forStored(DimensionState.COMPLETED, DimensionType.COMPLEXITY, 20.0,
                true, true)).isEqualTo(DimensionReason.PARSE_FAILURE);
    }

    @Test
    void aParseFailureOfTheCorrectionDoesNotExplainTheDimensionsThatAreNotStatic() {
        var parseFailure = StaticAnalysisReport.builder().parseFailure(true).build();

        assertThat(DimensionReason.forEvaluation(DimensionState.COMPLETED, DimensionType.CORRECTNESS,
                BigDecimal.TEN, parseFailure)).isNull();
        assertThat(DimensionReason.forStored(DimensionState.COMPLETED, DimensionType.PERFORMANCE, 20.0,
                true, true)).isNull();
    }

    @Test
    void aDimensionWhoseStateAlreadySaysEverythingCarriesNoReason() {
        assertThat(DimensionReason.forEvaluation(DimensionState.NOT_APPLICABLE, DimensionType.PERFORMANCE,
                BigDecimal.ZERO, null)).isNull();
        assertThat(DimensionReason.forEvaluation(DimensionState.PENDING_SANDBOX, DimensionType.CORRECTNESS,
                BigDecimal.TEN, null)).isNull();
        assertThat(DimensionReason.forStored(DimensionState.NOT_GRADED, DimensionType.STYLE, 20.0,
                false, true)).isNull();
        assertThat(DimensionReason.forStored(DimensionState.COMPLETED, DimensionType.STYLE, null,
                false, true)).isNull();
    }
}
