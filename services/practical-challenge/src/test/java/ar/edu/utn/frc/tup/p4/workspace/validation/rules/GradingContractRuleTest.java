package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractMode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProblem;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProperties;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** SUP-008 reports, for a Git push, the same grading contract the editor save enforces. */
class GradingContractRuleTest {

    private static final String SPRING_GRADING = "schemaVersion: 1\nprofile: java21-spring\nsuites:\n"
            + "  - id: students\n    points: 100\n    select:\n      classes: [ar.edu.utn.hidden.StudentPrefixHiddenTest]\n";

    private static final String SPRING_COMPOSITION = "{\"composition_version\":2,\"catalog_version\":1,"
            + "\"components\":[{\"id\":\"api\",\"technology_id\":\"java\",\"runtime_ref\":\"java\","
            + "\"function\":\"BACKEND\",\"mode\":\"HTTP_SERVICE\",\"root\":\".\",\"tasks\":[],"
            + "\"depends_on\":[],\"tests\":[],\"stack_id\":\"spring-boot\"}]}";

    private static final String JUNIT_GRADING = SPRING_GRADING.replace("java21-spring", "java21-junit");

    private static final String EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api\"],"
            + "\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[]}]}";

    private final GradingContractRule rule = rule(GradingContractMode.ON);

    @Test
    void reportsAProfileThePushedDescriptorDisagreesWith() {
        List<TemplateDiagnostic> findings = rule.evaluate(context(null, Map.of("tests/grading.yml", SPRING_GRADING)));

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.code()).isEqualTo("SUP-008");
            assertThat(finding.severity()).isEqualTo(DiagnosticSeverity.ERROR);
            assertThat(finding.branch()).isEqualTo(TemplateTree.TESTS);
            assertThat(finding.path()).isEqualTo("tests/grading.yml");
            assertThat(finding.params()).containsEntry("problem", GradingContractProblem.PROFILE_MISMATCH);
        });
    }

    @Test
    void acceptsTheSpringDescriptorOfASpringStackChallengeWithItsComposition() {
        assertThat(rule.evaluate(context(SpringContractStacks.SPRING_STACK,
                Map.of("tests/grading.yml", SPRING_GRADING), SPRING_COMPOSITION))).isEmpty();
    }

    @Test
    void reportsASpringStackChallengeWhoseCompositionDoesNotCarryTheStack() {
        assertThat(rule.evaluate(context(SpringContractStacks.SPRING_STACK,
                Map.of("tests/grading.yml", SPRING_GRADING)))).extracting(finding -> finding.params().get("problem"))
                .containsExactly(GradingContractProblem.WEB_STACK_NOT_COMPOSED);
    }

    @Test
    void reportsAnEvaluationPushedWithoutItsBlockAndNeverRewritesIt() {
        List<TemplateDiagnostic> findings = rule.evaluate(context(null, Map.of("tests/grading.yml", JUNIT_GRADING,
                "tests/composition-evaluation.json", EVALUATION)));

        assertThat(findings).extracting(finding -> finding.params().get("problem"))
                .containsExactly(GradingContractProblem.MAPPING_MISSING);
    }

    @Test
    void acceptsAPushedBlockThatSatisfiesTheContract() {
        assertThat(rule.evaluate(context(null, Map.of("tests/grading.yml",
                JUNIT_GRADING + "suite_to_component:\n  students: api\n",
                "tests/composition-evaluation.json", EVALUATION)))).isEmpty();
    }

    @Test
    void saysNothingWithoutADescriptorOrATestsBranch() {
        assertThat(rule.evaluate(context(null, Map.of()))).isEmpty();
        ValidationContext noTests = new ValidationContext(facts(null), new TemplateTree(TemplateTree.MAIN, "a".repeat(40),
                List.of()), TemplateTree.absent(TemplateTree.TESTS), new TemplateValidationProperties().limits(),
                Map.of(), List.of());
        assertThat(rule.evaluate(noTests)).isEmpty();
        assertThat(rule.code()).isEqualTo("SUP-008");
    }

    @Test
    void shadowReportsTheSameProblemAsAWarning() {
        List<TemplateDiagnostic> findings = rule(GradingContractMode.SHADOW)
                .evaluate(context(null, Map.of("tests/grading.yml", SPRING_GRADING)));

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(DiagnosticSeverity.WARN);
            assertThat(finding.params()).containsEntry("problem", GradingContractProblem.PROFILE_MISMATCH);
        });
    }

    @Test
    void offReportsNothing() {
        assertThat(rule(GradingContractMode.OFF)
                .evaluate(context(null, Map.of("tests/grading.yml", SPRING_GRADING)))).isEmpty();
    }

    @Test
    void pointsAtTheCompositionFileWhenItIsTheOneThatCannotBeRead() {
        List<TemplateDiagnostic> findings = rule.evaluate(context(null, Map.of("tests/grading.yml", JUNIT_GRADING,
                "tests/composition-evaluation.json", "{not json")));

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.path()).isEqualTo("tests/composition-evaluation.json");
            assertThat(finding.branch()).isEqualTo(TemplateTree.TESTS);
        });
    }

    @Test
    void findsTheLegacyDescriptorAtTheRootOfTheTestsBranch() {
        List<TemplateDiagnostic> findings = rule.evaluate(context(null, Map.of("grading.yml", SPRING_GRADING)));

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.path()).isEqualTo("grading.yml");
            assertThat(finding.branch()).isEqualTo(TemplateTree.TESTS);
            assertThat(finding.params()).containsEntry("problem", GradingContractProblem.PROFILE_MISMATCH);
        });
    }

    @Test
    void findsTheLegacyDescriptorUnderTheTemplateFolder() {
        List<TemplateDiagnostic> findings = rule.evaluate(context(null,
                Map.of("template/grading.yml", SPRING_GRADING)));

        assertThat(findings).singleElement().satisfies(finding ->
                assertThat(finding.path()).isEqualTo("template/grading.yml"));
    }

    private static GradingContractRule rule(GradingContractMode mode) {
        GradingContractProperties settings = new GradingContractProperties();
        settings.setMode(mode);
        return new GradingContractRule(new GradingContractService(new DispatchProfileResolver(
                new ToolchainRegistry(List.of(new JavaToolchainModule())), SpringContractStacks.dispatch(true)),
                settings));
    }

    private static ValidationContext context(String stackId, Map<String, String> testsFiles) {
        return context(stackId, testsFiles, null);
    }

    private static ValidationContext context(String stackId, Map<String, String> testsFiles, String composition) {
        Map<String, byte[]> blobs = new HashMap<>();
        if (composition != null) {
            blobs.put(ValidationContext.key(TemplateTree.MAIN, ".tpi/composition.json"),
                    composition.getBytes(StandardCharsets.UTF_8));
        }
        testsFiles.forEach((path, text) -> blobs.put(ValidationContext.key(TemplateTree.TESTS, path),
                text.getBytes(StandardCharsets.UTF_8)));
        return new ValidationContext(facts(stackId), new TemplateTree(TemplateTree.MAIN, "a".repeat(40), List.of()),
                new TemplateTree(TemplateTree.TESTS, "b".repeat(40), List.of()),
                new TemplateValidationProperties().limits(), blobs, List.of());
    }

    private static TemplateContentFacts facts(String stackId) {
        return new TemplateContentFacts(ProgrammingLanguage.JAVA, null, FrontendKind.NONE, JavaProjectLayout.INSTANCE,
                "", true, false, stackId);
    }
}
