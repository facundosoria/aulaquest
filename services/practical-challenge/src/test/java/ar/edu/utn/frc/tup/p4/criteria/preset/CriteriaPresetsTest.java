package ar.edu.utn.frc.tup.p4.criteria.preset;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.spec.NormalizedRubric;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionScore;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Every level preset is a valid rubric in every language, with the criteria that language supports. */
class CriteriaPresetsTest {

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();
    private final CriteriaPresets presets = new CriteriaPresets(catalog, new RubricValidator(catalog,
            new StaticAnalyzerRegistry(), new ToolchainRegistry(List.of(new JavaToolchainModule(),
                    new JavaScriptToolchainModule(), new TypeScriptToolchainModule()))));

    @Test
    void everyLevelIsValidAndAddsUpToOneHundredInEveryLanguage() {
        assertThat(presets.forLanguage(ProgrammingLanguage.SQL)).as("SQL has no code criteria").isEmpty();
        assertThat(presets.forLanguage(ProgrammingLanguage.CSHARP)).as("C# is not enabled in this fixture").isEmpty();
        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.JAVASCRIPT,
                ProgrammingLanguage.TYPESCRIPT)) {
            List<CriteriaPresets.Preset> found = presets.forLanguage(language);

            assertThat(found).as(language.name()).extracting(CriteriaPresets.Preset::id)
                    .containsExactly("introductory", "intermediate", "advanced");
            for (CriteriaPresets.Preset preset : found) {
                NormalizedRubric rubric = preset.rubric();
                assertThat(rubric.effective().dimensions().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                        .as(language + " " + preset.id()).isEqualByComparingTo("100.00");
                assertThat(rubric.effective().items().stream().map(NormalizedRubric.ItemWeight::weightInBlock)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("100.00");
            }
        }
    }

    @Test
    void theJavaPresetsKeepAllTheirCriteriaAndTheJavaScriptOnesDropWhatDoesNotApply() {
        assertThat(presets.forLanguage(ProgrammingLanguage.JAVA).get(2).rubric().document().criteria().items())
                .hasSize(10);
        assertThat(presets.forLanguage(ProgrammingLanguage.TYPESCRIPT).get(2).rubric().document().criteria().items())
                .extracting(item -> item.criterionId())
                .containsExactly("no_duplicated_code", "project_structure");
    }

    @Test
    void everyPresetRequiresTheSameCorrectnessMinimumOfFifty() {
        for (ProgrammingLanguage language : applicableLanguages()) {
            for (CriteriaPresets.Preset preset : presets.forLanguage(language)) {
                assertThat(preset.rubric().document().base().correctnessThreshold())
                        .as(language + " " + preset.id()).isEqualTo(50);
            }
        }
    }

    @Test
    void aCorrectnessBelowTheMinimumDoesNotPassEvenWhenTheQualityIsHigh() {
        QualityAggregator aggregator = new QualityAggregator();
        for (ProgrammingLanguage language : applicableLanguages()) {
            for (CriteriaPresets.Preset preset : presets.forLanguage(language)) {
                Integer minimum = preset.rubric().document().base().correctnessThreshold();
                EvaluationProfile profile = EvaluationProfile.builder()
                        .language(language)
                        .correctnessThreshold(BigDecimal.valueOf(minimum.longValue()))
                        .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(50))
                        .weight(DimensionType.CUSTOM_CRITERIA, BigDecimal.valueOf(50))
                        .build();
                var outcome = aggregator.aggregate(List.of(
                        completed(DimensionType.CORRECTNESS, EvaluationSource.SANDBOX, 40),
                        completed(DimensionType.CUSTOM_CRITERIA, EvaluationSource.STATIC, 100)), profile);

                assertThat(outcome.isCorrectnessCapped()).as(language + " " + preset.id()).isTrue();
                assertThat(outcome.getQuality()).as(language + " " + preset.id())
                        .isEqualByComparingTo("20");
            }
        }
    }

    private static List<ProgrammingLanguage> applicableLanguages() {
        return List.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.JAVASCRIPT, ProgrammingLanguage.TYPESCRIPT);
    }

    private static DimensionScore completed(DimensionType type, EvaluationSource source, int subScore) {
        return DimensionScore.builder().dimensionType(type).source(source)
                .state(DimensionState.COMPLETED).subScore(BigDecimal.valueOf(subScore)).build();
    }
}
