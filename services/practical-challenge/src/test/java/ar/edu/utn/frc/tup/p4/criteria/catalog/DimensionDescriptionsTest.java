package ar.edu.utn.frc.tup.p4.criteria.catalog;

import ar.edu.utn.frc.tup.p4.dtos.CorrectionRubricResponse;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DimensionDescriptionsTest {

    private static final List<String> LANGUAGES = List.of("es", "en", "pt");

    private static final CorrectionRubricResponse RUBRIC = new CorrectionRubricResponse("CUSTOM", null, null,
            "Rubric", 1, 60.0, new EvaluationRubricResponse.Weights(50, 20, 10, 20, null),
            List.of("NAMING", "LONG_METHOD"));

    @Test
    void everyDimensionHasANonBlankDescriptionInTheThreeLanguages() {
        for (String language : LANGUAGES) {
            for (DimensionType dimension : DimensionType.values()) {
                assertThat(DimensionDescriptions.describe(dimension, RUBRIC, language))
                        .as("%s in %s", dimension, language).isNotBlank();
            }
        }
    }

    @Test
    void everyStyleCheckHasANonBlankDescriptionInTheThreeLanguages() {
        for (String language : LANGUAGES) {
            for (StyleCheck check : StyleCheck.values()) {
                assertThat(CriterionDescriptorMessages.styleCheckDescription(check.name(), language))
                        .as("%s in %s", check, language).isNotBlank();
            }
        }
    }

    @Test
    void theStyleSentenceNamesTheChecksTheRubricEvaluated() {
        String description = DimensionDescriptions.describe(DimensionType.STYLE, RUBRIC, "en");

        assertThat(description).contains("It checks:")
                .contains(CriterionDescriptorMessages.styleCheckDescription("NAMING", "en"))
                .contains(CriterionDescriptorMessages.styleCheckDescription("LONG_METHOD", "en"))
                .doesNotContain(CriterionDescriptorMessages.styleCheckDescription("LARGE_CLASS", "en"));
    }

    @Test
    void theComplexitySentenceStatesThatTheMetricIsAnAveragePerFunction() {
        assertThat(DimensionDescriptions.describe(DimensionType.COMPLEXITY, RUBRIC, "es"))
                .contains("promedio de ramas extra por función");
        assertThat(DimensionDescriptions.describe(DimensionType.COMPLEXITY, RUBRIC, "en"))
                .contains("average number of extra branches per function");
        assertThat(DimensionDescriptions.describe(DimensionType.COMPLEXITY, RUBRIC, "pt"))
                .contains("média de ramos extras por função");
    }

    @Test
    void theCorrectnessSentenceCarriesTheRealMinimumOfTheRubric() {
        assertThat(DimensionDescriptions.describe(DimensionType.CORRECTNESS, RUBRIC, "en")).contains("60%");
        assertThat(DimensionDescriptions.describe(DimensionType.CORRECTNESS, RUBRIC, "es")).contains("60%");
        assertThat(DimensionDescriptions.describe(DimensionType.CORRECTNESS, RUBRIC, "pt")).contains("60%");
    }

    @Test
    void aDimensionTheRubricWeighsZeroSaysItDoesNotCount() {
        var zeroComplexity = new CorrectionRubricResponse("CUSTOM", null, null, "Rubric", 1, 60.0,
                new EvaluationRubricResponse.Weights(100, 0, 0, 0, null), List.of());

        assertThat(DimensionDescriptions.describe(DimensionType.COMPLEXITY, zeroComplexity, "en"))
                .contains("weighs 0");
        assertThat(DimensionDescriptions.describe(DimensionType.CORRECTNESS, zeroComplexity, "en"))
                .doesNotContain("weighs 0");
    }

    @Test
    void aLegacyCorrectionWithoutRubricStillExplainsTheDimension() {
        assertThat(DimensionDescriptions.describe(DimensionType.STYLE, null, "es")).isNotBlank();
        assertThat(DimensionDescriptions.describe(null, RUBRIC, "es")).isNull();
    }
}
