package ar.edu.utn.frc.tup.p4.engine.profile;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The suggested C# rubric is available to a caller but never wired as a default: existing C# challenges keep
 * their correctness-only rubric until a professor opts in.
 */
class CSharpEvaluationPresetTest {

    @Test
    void suggestsCorrectnessDominantWithComplexityAndStyleAtLowerWeights() {
        EvaluationProfile preset = CSharpEvaluationPreset.suggested();

        assertThat(preset.getId()).isEqualTo(CSharpEvaluationPreset.ID);
        assertThat(preset.getVersion()).isEqualTo(CSharpEvaluationPreset.VERSION);
        assertThat(preset.getLanguage()).isEqualTo(ProgrammingLanguage.CSHARP);
        assertThat(preset.getCorrectnessThreshold()).isEqualByComparingTo(BigDecimal.valueOf(50));
        assertThat(preset.weightOf(DimensionType.CORRECTNESS)).isEqualByComparingTo(BigDecimal.valueOf(60));
        assertThat(preset.weightOf(DimensionType.COMPLEXITY)).isEqualByComparingTo(BigDecimal.valueOf(20));
        assertThat(preset.weightOf(DimensionType.STYLE)).isEqualByComparingTo(BigDecimal.valueOf(20));
        assertThat(preset.weightOf(DimensionType.PERFORMANCE)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void evaluatesTheThreeOriginalStyleCriteriaWhenTheRubricDoesNotChoose() {
        EvaluationProfile preset = CSharpEvaluationPreset.suggested();

        assertThat(preset.getStyleChecks()).containsExactly(StyleCheck.NAMING, StyleCheck.LONG_METHOD,
                StyleCheck.DUPLICATE_LITERAL);
        assertThat(preset.hasCriteria()).isFalse();
    }

    @Test
    void everyCallGetsItsOwnInstanceSoACallerMayAdjustIt() {
        EvaluationProfile first = CSharpEvaluationPreset.suggested();
        EvaluationProfile second = CSharpEvaluationPreset.suggested();

        assertThat(first).isNotSameAs(second);
        assertThat(first.getWeights()).isEqualTo(second.getWeights());
    }
}
