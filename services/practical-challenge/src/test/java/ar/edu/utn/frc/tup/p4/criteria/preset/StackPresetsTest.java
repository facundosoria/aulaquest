package ar.edu.utn.frc.tup.p4.criteria.preset;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.model.ComponentScope;
import ar.edu.utn.frc.tup.p4.criteria.preset.CriteriaPresets.ChallengeShape;
import ar.edu.utn.frc.tup.p4.criteria.spec.NormalizedRubric;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Los presets por stack y por composición: ids nuevos, correctness de al menos 50, el criterio de endpoints vacío
 * para que el profesor lo complete, y los tres niveles originales sin cambios.
 */
class StackPresetsTest {

    private static final ComponentScope API = new ComponentScope("api", "components/api", ProgrammingLanguage.JAVA,
            "BACKEND");

    private static final ComponentScope WEB = new ComponentScope("web", "components/web",
            ProgrammingLanguage.TYPESCRIPT, "FRONTEND");

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    private final CriteriaPresets presets = new CriteriaPresets(catalog, new RubricValidator(catalog,
            new StaticAnalyzerRegistry(), new ToolchainRegistry(List.of(new JavaToolchainModule(),
                    new JavaScriptToolchainModule(), new TypeScriptToolchainModule(), new CSharpToolchainModule()))));

    @Test
    void aPlainBackendGetsTheThreeLevelsAndTheBasicApi() {
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.JAVA, null, List.of())))
                .containsExactly("introductory", "intermediate", "advanced", "api-basic");
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.CSHARP, null, List.of())))
                .containsExactly("introductory", "intermediate", "advanced", "api-basic");
    }

    @Test
    void theStackPresetsAppearOnlyWhereTheyFit() {
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.JAVA, CriteriaPresets.SPRING_BOOT, List.of())))
                .contains("spring-web").doesNotContain("aspnet-web", "fullstack");
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.CSHARP, CriteriaPresets.ASPNET_CORE, List.of())))
                .contains("aspnet-web").doesNotContain("spring-web", "fullstack");
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.JAVA, CriteriaPresets.ASPNET_CORE, List.of())))
                .doesNotContain("spring-web", "aspnet-web");
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.TYPESCRIPT, null, List.of())))
                .containsExactly("introductory", "intermediate", "advanced");
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.SQL, null, List.of()))).isEmpty();
    }

    @Test
    void theFullstackPresetPointsEachCriterionAtItsComponent() {
        List<CriteriaPresets.Preset> found = presets.forChallenge(new ChallengeShape(ProgrammingLanguage.JAVA,
                CriteriaPresets.SPRING_BOOT, List.of(API, WEB)));

        CriteriaPresets.Preset fullstack = found.stream().filter(preset -> preset.id().equals("fullstack"))
                .findFirst().orElseThrow();
        List<RubricDocument.Item> items = fullstack.rubric().document().criteria().items();
        assertThat(items).filteredOn(item -> "api".equals(item.component())).extracting(RubricDocument.Item::criterionId)
                .containsExactly("required_endpoints", "short_functions", "clear_naming", "error_handling",
                        "no_dead_code");
        assertThat(items).filteredOn(item -> "web".equals(item.component())).extracting(RubricDocument.Item::criterionId)
                .containsExactly("short_functions", "clear_naming", "no_debug_code", "no_dead_code");
        assertThat(items).filteredOn(item -> "web".equals(item.component()))
                .allSatisfy(item -> assertThat(item.componentLanguage()).isEqualTo(ProgrammingLanguage.TYPESCRIPT));
        assertThat(items).filteredOn(item -> item.component() == null).extracting(RubricDocument.Item::criterionId)
                .containsExactly("project_structure");
    }

    @Test
    void theFullstackPresetIsOfferedOnlyWithABackendAndAFrontend() {
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.JAVA, null, List.of(API)))).doesNotContain("fullstack");
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.JAVA, null, List.of(WEB)))).doesNotContain("fullstack");
        assertThat(ids(new ChallengeShape(ProgrammingLanguage.JAVA, null, List.of(API, WEB))))
                .contains("fullstack");
    }

    @Test
    void everyNewPresetKeepsHalfOfTheGradeForCorrectnessAndAddsUpToOneHundred() {
        List<CriteriaPresets.Preset> all = presets.forChallenge(new ChallengeShape(ProgrammingLanguage.JAVA,
                CriteriaPresets.SPRING_BOOT, List.of(API, WEB)));
        List<CriteriaPresets.Preset> stack = all.stream().filter(preset -> presets.stackIds().contains(preset.id()))
                .toList();

        assertThat(stack).extracting(CriteriaPresets.Preset::id).containsExactly("api-basic", "spring-web",
                "fullstack");
        for (CriteriaPresets.Preset preset : stack) {
            NormalizedRubric rubric = preset.rubric();
            assertThat(rubric.document().base().weights().correctness()).as(preset.id())
                    .isGreaterThanOrEqualTo(50);
            assertThat(rubric.document().base().correctnessThreshold()).as(preset.id()).isEqualTo(50);
            assertThat(rubric.effective().dimensions().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                    .as(preset.id()).isEqualByComparingTo("100.00");
            assertThat(rubric.effective().items().stream().map(NormalizedRubric.ItemWeight::weightInBlock)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)).as(preset.id()).isEqualByComparingTo("100.00");
        }
    }

    @Test
    void theEndpointsCriterionComesEmptyForTheProfessorToFill() {
        CriteriaPresets.Preset basic = presets.forChallenge(new ChallengeShape(ProgrammingLanguage.JAVA, null,
                List.of())).stream().filter(preset -> preset.id().equals("api-basic")).findFirst().orElseThrow();

        RubricDocument.Item endpoints = basic.rubric().document().criteria().items().stream()
                .filter(item -> item.criterionId().equals("required_endpoints")).findFirst().orElseThrow();

        assertThat(endpoints.params()).containsEntry("endpoints", List.of());
    }

    @Test
    void theOriginalLevelsAreExactlyWhatTheLanguageAloneGives() {
        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.TYPESCRIPT,
                ProgrammingLanguage.CSHARP, ProgrammingLanguage.JAVASCRIPT)) {
            List<CriteriaPresets.Preset> levels = presets.forLanguage(language);
            List<CriteriaPresets.Preset> forChallenge = presets.forChallenge(new ChallengeShape(language, null,
                    List.of())).stream().filter(preset -> presets.ids().contains(preset.id())).toList();

            assertThat(forChallenge).as(language.name()).isEqualTo(levels);
        }
    }

    private List<String> ids(ChallengeShape shape) {
        return presets.forChallenge(shape).stream().map(CriteriaPresets.Preset::id).toList();
    }
}
