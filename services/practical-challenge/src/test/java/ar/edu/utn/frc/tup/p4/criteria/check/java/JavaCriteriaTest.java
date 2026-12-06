package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdEngine;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The six Java criteria on a clean project and on one with known violations: exact scores and evidence. */
class JavaCriteriaTest {

    private static final String CALCULATOR = "src/main/java/demo/Calculator.java";
    private static final String MAIN = "src/main/java/demo/Main.java";

    private final CriteriaConfiguration config = new CriteriaConfiguration();

    @Test
    void theCleanProjectScoresOneHundredInEveryCriterionWithoutEvidence() {
        for (CriterionCheck check : javaCriteria()) {
            CriterionOutcome outcome = run(check, JavaSamples.clean(), Map.of());

            assertThat(outcome.status()).as(check.descriptor().id()).isEqualTo(CriterionStatus.COMPLETED);
            assertThat(outcome.score()).as(check.descriptor().id()).isEqualByComparingTo("100.00");
            assertThat(outcome.evidence()).as(check.descriptor().id()).isEmpty();
            assertThat(outcome.tool()).isEqualTo("pmd");
            assertThat(outcome.toolVersion()).isEqualTo(PmdEngine.version());
            assertThat(outcome.interpretation()).isNotEmpty();
        }
    }

    @Test
    void shortFunctionsFlagsTheLongParameterListAndTheDeepNesting() {
        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), JavaSamples.violations(), Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("80.00");
        assertThat(outcome.measures()).containsEntry("functions", "5").containsEntry("functions_over_a_limit", "1");
        assertThat(summary(outcome)).containsExactly(
                CALCULATOR + ":11 ExcessiveParameterList La función 'compute' recibe 6 parámetros (máximo 4)",
                CALCULATOR + ":17 NestingDepth La función 'compute' anida 4 niveles de control (máximo 3)");
    }

    @Test
    void shortFunctionsHonorsTheLimitsOfTheRubricExactly() {
        String body = "class Long {\n  void many() {\n" + "    int v = 0;\n".repeat(10) + "  }\n}\n";
        List<SourceFile> files = List.of(file("Long.java", body));

        // The method has 1 (itself) + 10 statements = 11.
        assertThat(run(config.shortFunctionsCriterion(), files, Map.of("max_statements", 11)).score())
                .isEqualByComparingTo("100.00");
        CriterionOutcome tight = run(config.shortFunctionsCriterion(), files, Map.of("max_statements", 10));
        assertThat(tight.score()).isEqualByComparingTo("0.00");
        assertThat(summary(tight)).containsExactly("Long.java:2 NcssCount La función 'many' tiene 11 sentencias "
                + "(máximo 10)");
    }

    @Test
    void shortFunctionsCountsCyclomaticComplexityAgainstTheLimit() {
        String body = "class Branches {\n  int pick(int a) {\n    if (a > 1) { return 1; }\n"
                + "    if (a > 2) { return 2; }\n    if (a > 3) { return 3; }\n    return 0;\n  }\n}\n";
        List<SourceFile> files = List.of(file("Branches.java", body));

        assertThat(run(config.shortFunctionsCriterion(), files, Map.of("max_complexity", 4)).score())
                .isEqualByComparingTo("100.00");
        CriterionOutcome strict = run(config.shortFunctionsCriterion(), files, Map.of("max_complexity", 3));
        assertThat(strict.score()).isEqualByComparingTo("0.00");
        assertThat(summary(strict)).containsExactly("Branches.java:2 CyclomaticComplexity La función 'pick' tiene "
                + "complejidad ciclomática 4 (máximo 3)");
    }

    @Test
    void singleResponsibilityFlagsClassesWithTooManyMethodsFieldsOrLines() {
        Map<String, Object> strict = Map.of("max_methods", 3, "max_fields", 3, "check_god_class", false);
        CriterionOutcome outcome = run(config.singleResponsibilityCriterion(), JavaSamples.violations(), strict);

        assertThat(outcome.score()).isEqualByComparingTo("50.00");
        assertThat(summary(outcome)).containsExactly(
                CALCULATOR + ":6 TooManyMethods La clase 'Calculator' declara más de 3 métodos");
        String longFile = "class Big {\n" + "  void a() { }\n".repeat(60) + "}\n";
        CriterionOutcome lines = run(config.singleResponsibilityCriterion(),
                List.of(file("Big.java", longFile)), Map.of("max_methods", 100, "max_file_lines", 50,
                        "check_god_class", false));
        assertThat(lines.score()).isEqualByComparingTo("0.00");
        assertThat(summary(lines)).containsExactly("Big.java:1 FileLength El archivo tiene 63 líneas (máximo 50)");
    }

    @Test
    void clearNamingFlagsShortNamesAndBrokenConventionsButExcusesTheAllowedOnes() {
        CriterionOutcome outcome = run(config.clearNamingCriterion(), JavaSamples.violations(), Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("61.11");
        assertThat(outcome.measures()).containsEntry("declarations", "18")
                .containsEntry("declarations_with_a_problem", "7");
        assertThat(summary(outcome)).containsExactly(
                CALCULATOR + ":11 ShortVariable El nombre 'a' es demasiado corto (mínimo 3 caracteres)",
                CALCULATOR + ":11 ShortVariable El nombre 'b' es demasiado corto (mínimo 3 caracteres)",
                CALCULATOR + ":11 ShortVariable El nombre 'c' es demasiado corto (mínimo 3 caracteres)",
                CALCULATOR + ":11 ShortVariable El nombre 'd' es demasiado corto (mínimo 3 caracteres)",
                CALCULATOR + ":11 ShortVariable El nombre 'f' es demasiado corto (mínimo 3 caracteres)",
                CALCULATOR + ":13 ShortVariable El nombre 'r' es demasiado corto (mínimo 3 caracteres)",
                CALCULATOR + ":40 MethodNamingConventions El método 'BadName' no sigue la convención camelCase");
    }

    @Test
    void clearNamingAllowsTheNamesTheRubricListsAndCanSkipTheConventions() {
        Map<String, Object> lenient = Map.of("allowed_short_names", List.of("a", "b", "c", "d", "e", "f", "r"),
                "check_conventions", false);

        CriterionOutcome outcome = run(config.clearNamingCriterion(), JavaSamples.violations(), lenient);

        assertThat(outcome.score()).isEqualByComparingTo("100.00");
        assertThat(outcome.evidence()).isEmpty();
    }

    @Test
    void noDeadCodeFindsEveryKindOfUnusedDeclaration() {
        CriterionOutcome outcome = run(config.noDeadCodeCriterion(), JavaSamples.violations(), Map.of());

        assertThat(outcome.measures()).containsEntry("unused", "6");
        assertThat(summary(outcome)).containsExactly(
                CALCULATOR + ":3 UnnecessaryImport El import 'java.util.List' no hace falta",
                CALCULATOR + ":8 UnusedPrivateField El atributo privado 'unusedField' nunca se usa",
                CALCULATOR + ":11 UnusedFormalParameter El parámetro 'e' nunca se usa",
                CALCULATOR + ":11 UnusedFormalParameter El parámetro 'f' nunca se usa",
                CALCULATOR + ":12 UnusedLocalVariable La variable local 'leftover' nunca se usa",
                CALCULATOR + ":27 UnusedPrivateMethod El método privado 'neverCalled' nunca se llama");
        assertThat(outcome.score()).isEqualByComparingTo(
                JavaCriterionSupport.proportion(Integer.parseInt(outcome.measures().get("declarations")), 6));
    }

    @Test
    void noDeadCodeNeverBlamesTheStudentForTheArgsOfMain() {
        CriterionOutcome outcome = run(config.noDeadCodeCriterion(), JavaSamples.clean(), Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("100.00");
    }

    @Test
    void noDeadCodeCanSwitchOffKindsAndIsNotApplicableWhenAllAreOff() {
        Map<String, Object> onlyImports = Map.of("check_fields", false, "check_variables", false,
                "check_methods", false, "check_parameters", false);

        CriterionOutcome imports = run(config.noDeadCodeCriterion(), JavaSamples.violations(), onlyImports);
        CriterionOutcome none = run(config.noDeadCodeCriterion(), JavaSamples.violations(),
                Map.of("check_fields", false, "check_variables", false, "check_methods", false,
                        "check_parameters", false, "check_imports", false));

        assertThat(summary(imports)).containsExactly(
                CALCULATOR + ":3 UnnecessaryImport El import 'java.util.List' no hace falta");
        assertThat(none.status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void errorHandlingLosesTwentyFivePointsPerProblem() {
        CriterionOutcome outcome = run(config.errorHandlingCriterion(), JavaSamples.violations(), Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("0.00");
        assertThat(summary(outcome)).containsExactly(
                CALCULATOR + ":34 AvoidCatchingGenericException Se captura Exception, una excepción demasiado "
                        + "genérica; capturá la más específica posible",
                CALCULATOR + ":34 EmptyCatchBlock El bloque catch está vacío: el error se ignora en silencio",
                MAIN + ":8 AvoidCatchingGenericException Se captura RuntimeException, una excepción demasiado "
                        + "genérica; capturá la más específica posible",
                MAIN + ":9 PreserveStackTrace Se lanza una excepción nueva sin conservar la causa original");
        Map<String, Object> onlyEmpty = Map.of("forbid_catch_generic", false, "keep_stack_trace", false,
                "forbid_generic_throws", false);
        assertThat(run(config.errorHandlingCriterion(), JavaSamples.violations(), onlyEmpty).score())
                .isEqualByComparingTo("75.00");
    }

    @Test
    void noDebugCodeAcceptsTheOutputOfMainByDefaultAndFlagsItOnRequest() {
        CriterionOutcome byDefault = run(config.noDebugCodeCriterion(), JavaSamples.violations(), Map.of());
        CriterionOutcome strict = run(config.noDebugCodeCriterion(), JavaSamples.violations(),
                Map.of("allow_in_main", false));

        assertThat(byDefault.score()).isEqualByComparingTo("90.00");
        assertThat(summary(byDefault)).containsExactly(CALCULATOR + ":36 SystemPrintln Hay una salida por consola "
                + "(System.out o System.err) que parece de depuración");
        assertThat(strict.score()).isEqualByComparingTo("80.00");
        assertThat(strict.evidence()).extracting(Evidence::file).containsExactly(CALCULATOR, MAIN);
    }

    @Test
    void theSameInputGivesTheSameOutcome() {
        for (CriterionCheck check : javaCriteria()) {
            assertThat(run(check, JavaSamples.violations(), Map.of()))
                    .isEqualTo(run(check, JavaSamples.violations(), Map.of()));
        }
    }

    @Test
    void theOrderOfTheFilesDoesNotChangeTheOutcome() {
        List<SourceFile> reversed = new ArrayList<>(JavaSamples.violations());
        java.util.Collections.reverse(reversed);

        for (CriterionCheck check : javaCriteria()) {
            assertThat(run(check, reversed, Map.of())).isEqualTo(run(check, JavaSamples.violations(), Map.of()));
        }
    }

    @Test
    void aProjectWithoutJavaFilesDoesNotApplyInsteadOfScoringZero() {
        List<SourceFile> readme = List.of(file("README.md", "# hola"));

        for (CriterionCheck check : javaCriteria()) {
            assertThat(run(check, readme, Map.of()).status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
        }
    }

    @Test
    void aFileThatDoesNotParseCountsNoUnitsAndIsListed() {
        List<SourceFile> broken = List.of(file("Broken.java", "class Broken { void m( { }"));

        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), broken, Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void aProjectOverTheLimitsIsPendingAndNeverZero() {
        List<SourceFile> huge = new ArrayList<>();
        for (int index = 0; index <= PmdEngine.MAX_FILES; index++) {
            huge.add(file("F" + index + ".java", "class F" + index + " { void run() { } }"));
        }

        CriterionOutcome outcome = run(config.shortFunctionsCriterion(), huge, Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.score()).isNull();
        assertThat(outcome.reason()).contains("archivos Java");
    }

    @Test
    void aRunThatTimesOutIsPendingWithTheExactToolVersion() {
        CriterionCheck check = new CriteriaConfiguration(new PmdEngine(1)).shortFunctionsCriterion();

        CriterionOutcome outcome = run(check, JavaSamples.violations(), Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.toolVersion()).isEqualTo(PmdEngine.version());
        assertThat(outcome.score()).isNull();
    }

    private List<CriterionCheck> javaCriteria() {
        return List.of(config.shortFunctionsCriterion(), config.singleResponsibilityCriterion(),
                config.clearNamingCriterion(), config.noDeadCodeCriterion(), config.errorHandlingCriterion(),
                config.noDebugCodeCriterion());
    }

    private CriterionOutcome run(CriterionCheck check, List<SourceFile> files, Map<String, Object> overrides) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        params.putAll(overrides);
        return check.evaluate(new CheckInput(ProgrammingLanguage.JAVA, files, params));
    }

    private List<String> summary(CriterionOutcome outcome) {
        return outcome.evidence().stream()
                .map(evidence -> evidence.file() + ":" + evidence.line() + " " + evidence.rule() + " "
                        + evidence.message()).toList();
    }

    private SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
