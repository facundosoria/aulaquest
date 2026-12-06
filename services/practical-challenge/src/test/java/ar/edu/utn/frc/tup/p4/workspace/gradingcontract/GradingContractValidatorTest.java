package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractInput.DispatchExpectation;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Mode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Request;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Verdict;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.CSHARP_COMPOSITION;
import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.CSHARP_EVALUATION;
import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.CSHARP_GRADING_AFTER_FIX;
import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.CSHARP_GRADING_BEFORE_FIX;
import static ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractSamples.SPRING_GRADING;
import static org.assertj.core.api.Assertions.assertThat;

/** The grading contract over the real samples and every edge the Sandbox enforces. */
class GradingContractValidatorTest {

    private static final DispatchExpectation DOTNET = new DispatchExpectation(true, "dotnet10-mstest",
            "el lenguaje C#");

    private static final DispatchExpectation JAVA_JUNIT = new DispatchExpectation(true, "java21-junit",
            "el lenguaje Java");

    private final GradingContractValidator validator = GradingContractValidator.standard();

    // ---- composition: one selected component -------------------------------------------------------------------

    @Test
    void writesTheOnlyValidBlockWhenOneComponentIsSelected() {
        Verdict verdict = validator.validate(request(CSHARP_GRADING_BEFORE_FIX, CSHARP_GRADING_BEFORE_FIX,
                evaluation(CSHARP_EVALUATION), composition(CSHARP_COMPOSITION), DOTNET, Mode.NORMALIZE));

        assertThat(verdict.problems()).isEmpty();
        assertThat(verdict.rewrite()).isPresent();
        GradingDescriptor written = GradingDescriptor.read(verdict.rewrite().get()).descriptor().orElseThrow();
        assertThat(written.suiteToComponent()).isEqualTo(Map.of("students", "api"));
        assertThat(verdict.rewrite().get()).startsWith(CSHARP_GRADING_BEFORE_FIX)
                .contains(SuiteToComponentBlock.GENERATED_NOTE);
    }

    @Test
    void writesTheBlockOnTheFirstSaveOfTheDescriptor() {
        Verdict verdict = validator.validate(request(CSHARP_GRADING_BEFORE_FIX, null, evaluation(CSHARP_EVALUATION),
                composition(CSHARP_COMPOSITION), DOTNET, Mode.NORMALIZE));

        assertThat(verdict.problems()).isEmpty();
        assertThat(verdict.rewrite()).isPresent();
    }

    @Test
    void keepsTheValidBlockTheTeacherWrote() {
        Verdict verdict = validator.validate(request(CSHARP_GRADING_AFTER_FIX, CSHARP_GRADING_BEFORE_FIX,
                evaluation(CSHARP_EVALUATION), composition(CSHARP_COMPOSITION), DOTNET, Mode.NORMALIZE));

        assertThat(verdict.problems()).isEmpty();
        assertThat(verdict.rewrite()).isEmpty();
    }

    @Test
    void refusesAWrongBlockTheTeacherWroteInThisSaveInsteadOfOverwritingIt() {
        String wrong = CSHARP_GRADING_BEFORE_FIX + "suite_to_component:\n  students: web\n";

        Verdict verdict = validator.validate(request(wrong, CSHARP_GRADING_BEFORE_FIX, evaluation(CSHARP_EVALUATION),
                composition(CSHARP_COMPOSITION), DOTNET, Mode.NORMALIZE));

        assertThat(verdict.rewrite()).isEmpty();
        assertThat(codes(verdict)).containsExactly(GradingContractProblem.COMPONENT_NOT_SELECTED);
        assertThat(verdict.problems().get(0).message()).contains("'students'", "'web'", "api");
    }

    @Test
    void regeneratesAStaleBlockTheTeacherDidNotTouch() {
        String stale = CSHARP_GRADING_BEFORE_FIX + "suite_to_component:\n  students: backend\n";

        Verdict verdict = validator.validate(request(stale, stale, evaluation(CSHARP_EVALUATION),
                composition(CSHARP_COMPOSITION), DOTNET, Mode.NORMALIZE));

        assertThat(verdict.problems()).isEmpty();
        assertThat(GradingDescriptor.read(verdict.rewrite().orElseThrow()).descriptor().orElseThrow()
                .suiteToComponent()).isEqualTo(Map.of("students", "api"));
    }

    @Test
    void verifyReportsTheMissingBlockWithTheBlockToWrite() {
        Verdict verdict = validator.validate(request(CSHARP_GRADING_BEFORE_FIX, CSHARP_GRADING_BEFORE_FIX,
                evaluation(CSHARP_EVALUATION), composition(CSHARP_COMPOSITION), DOTNET, Mode.VERIFY));

        assertThat(verdict.rewrite()).isEmpty();
        assertThat(codes(verdict)).containsExactly(GradingContractProblem.MAPPING_MISSING);
        assertThat(verdict.problems().get(0).message()).contains("suite_to_component: {students: api}");
        assertThat(verdict.missingPieces().get(0)).startsWith("tests/grading.yml: ");
    }

    @Test
    void verifyAcceptsTheManuallyFixedRepository() {
        Verdict verdict = validator.validate(request(CSHARP_GRADING_AFTER_FIX, CSHARP_GRADING_AFTER_FIX,
                evaluation(CSHARP_EVALUATION), composition(CSHARP_COMPOSITION), DOTNET, Mode.VERIFY));

        assertThat(verdict.satisfied()).isTrue();
    }

    // ---- composition: several selected components ----------------------------------------------------------------

    @Test
    void refusesSeveralSelectedComponentsWithoutAnExplicitBlock() {
        Verdict verdict = validator.validate(request(twoSuites(""), null, twoSelected(), null, JAVA_JUNIT,
                Mode.NORMALIZE));

        assertThat(verdict.rewrite()).isEmpty();
        assertThat(codes(verdict)).containsExactly(GradingContractProblem.MAPPING_MISSING);
        assertThat(verdict.problems().get(0).message()).contains("2 componentes seleccionados", "api, web",
                "unit, ui");
    }

    @Test
    void acceptsAnExplicitBlockOverSeveralSelectedComponents() {
        Verdict verdict = validator.validate(request(twoSuites("suite_to_component:\n  unit: api\n  ui: web\n"),
                null, twoSelected(), null, JAVA_JUNIT, Mode.NORMALIZE));

        assertThat(verdict.problems()).isEmpty();
        assertThat(verdict.rewrite()).isEmpty();
    }

    @Test
    void refusesASuiteLeftOutOfTheBlock() {
        Verdict verdict = validator.validate(request(twoSuites("suite_to_component:\n  unit: api\n"), null,
                twoSelected(), null, JAVA_JUNIT, Mode.NORMALIZE));

        assertThat(codes(verdict)).containsExactly(GradingContractProblem.MAPPING_INCOMPLETE);
        assertThat(verdict.problems().get(0).message()).contains("ui");
    }

    @Test
    void refusesASuiteTheDescriptorDoesNotDeclare() {
        Verdict verdict = validator.validate(request(twoSuites(
                "suite_to_component:\n  unit: api\n  ui: web\n  e2e: web\n"), null, twoSelected(), null, JAVA_JUNIT,
                Mode.NORMALIZE));

        assertThat(codes(verdict)).containsExactly(GradingContractProblem.MAPPING_UNKNOWN_SUITE);
    }

    @Test
    void refusesASuiteThatMatchesNoComponent() {
        Verdict verdict = validator.validate(request(twoSuites("suite_to_component:\n  unit: api\n  ui: mobile\n"),
                null, twoSelected(), composition(twoComponents()), JAVA_JUNIT, Mode.NORMALIZE));

        assertThat(codes(verdict)).containsExactly(GradingContractProblem.COMPONENT_UNKNOWN);
        assertThat(verdict.problems().get(0).message()).contains("'mobile'");
    }

    // ---- composition: edges ----------------------------------------------------------------------------------

    @Test
    void acceptsAnEvaluationWhoseDescriptorHasNoSuite() {
        String noSuites = "schemaVersion: 1\nprofile: dotnet10-mstest\nsuites: []\n";

        Verdict verdict = validator.validate(request(noSuites, noSuites, evaluation(CSHARP_EVALUATION),
                composition(CSHARP_COMPOSITION), DOTNET, Mode.NORMALIZE));

        assertThat(verdict.rewrite()).isEmpty();
        assertThat(verdict.satisfied()).isTrue();
    }

    @Test
    void acceptsACoverageWhereOneSelectedComponentHasNoSuite() {
        // S4: a selected component that no suite scores is published with the COMPONENT_NOT_SCORED warning, not
        // refused; only a suite left out of the block is a problem.
        String oneSuite = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: unit\n    points: 50\n"
                + "suite_to_component:\n  unit: api\n";

        Verdict verdict = validator.validate(request(oneSuite, null, twoSelected(), composition(twoComponents()),
                JAVA_JUNIT, Mode.NORMALIZE));

        assertThat(verdict.problems()).isEmpty();
        assertThat(verdict.satisfied()).isTrue();
    }

    @Test
    void withoutSuitesABlockThatNamesOneIsStillRefused() {
        String noSuites = "schemaVersion: 1\nprofile: dotnet10-mstest\nsuites: []\n"
                + "suite_to_component:\n  students: api\n";

        Verdict verdict = validator.validate(request(noSuites, noSuites, evaluation(CSHARP_EVALUATION),
                composition(CSHARP_COMPOSITION), DOTNET, Mode.NORMALIZE));

        assertThat(codes(verdict)).containsExactly(GradingContractProblem.MAPPING_UNKNOWN_SUITE);
    }

    @Test
    void refusesABlockWrittenWithoutAnEvaluation() {
        Verdict verdict = validator.validate(request(CSHARP_GRADING_AFTER_FIX, CSHARP_GRADING_BEFORE_FIX, null, null,
                DOTNET, Mode.NORMALIZE));

        assertThat(codes(verdict)).containsExactly(GradingContractProblem.MAPPING_WITHOUT_EVALUATION);
    }

    @Test
    void removesAnUntouchedBlockOnceTheEvaluationIsGone() {
        Verdict verdict = validator.validate(request(CSHARP_GRADING_AFTER_FIX, CSHARP_GRADING_AFTER_FIX, null, null,
                DOTNET, Mode.NORMALIZE));

        assertThat(verdict.problems()).isEmpty();
        assertThat(verdict.rewrite()).contains(CSHARP_GRADING_BEFORE_FIX);
    }

    @Test
    void leavesAnEvaluationWithoutSelectionToThePublicationBlockers() {
        EvaluationDocument noSelection = new EvaluationDocument(2, List.of(), List.of());

        Verdict verdict = validator.validate(request(CSHARP_GRADING_BEFORE_FIX, null, noSelection, null, DOTNET,
                Mode.NORMALIZE));

        assertThat(verdict.satisfied()).isTrue();
        assertThat(verdict.rewrite()).isEmpty();
    }

    @Test
    void aChallengeWithoutCompositionNeedsNoBlock() {
        Verdict verdict = validator.validate(request(CSHARP_GRADING_BEFORE_FIX, null, null, null, DOTNET,
                Mode.NORMALIZE));

        assertThat(verdict.satisfied()).isTrue();
        assertThat(verdict.rewrite()).isEmpty();
    }

    @Test
    void refusesADescriptorThatIsNotYaml() {
        Verdict verdict = validator.validate(request("suites: [", null, null, null, DOTNET, Mode.NORMALIZE));

        assertThat(codes(verdict)).containsExactly(GradingContractProblem.DESCRIPTOR_UNREADABLE);
    }

    @Test
    void refusesRepeatedSuiteIds() {
        String repeated = "profile: dotnet10-mstest\nsuites:\n  - id: a\n  - id: a\n";

        assertThat(codes(validator.validate(request(repeated, null, null, null, DOTNET, Mode.NORMALIZE))))
                .containsExactly(GradingContractProblem.DESCRIPTOR_UNREADABLE);
    }

    @Test
    void checksNothingWithoutADescriptor() {
        assertThat(validator.validate(request(null, null, evaluation(CSHARP_EVALUATION), null, DOTNET,
                Mode.NORMALIZE)).satisfied()).isTrue();
    }

    // ---- profile -------------------------------------------------------------------------------------------------

    @Test
    void refusesTheSpringProfileOnAChallengeDispatchedAsJunit() {
        Verdict verdict = validator.validate(request(SPRING_GRADING, SPRING_GRADING, null, null, JAVA_JUNIT,
                Mode.NORMALIZE));

        assertThat(codes(verdict)).containsExactly(GradingContractProblem.PROFILE_MISMATCH);
        assertThat(verdict.problems().get(0).message()).contains("'java21-spring'", "'java21-junit'",
                "el lenguaje Java");
    }

    @Test
    void acceptsTheSpringProfileOnAChallengeDispatchedWithIt() {
        DispatchExpectation spring = new DispatchExpectation(true, "java21-spring", "el stack spring-boot");

        assertThat(validator.validate(request(SPRING_GRADING, SPRING_GRADING, null, null, spring, Mode.VERIFY))
                .satisfied()).isTrue();
    }

    @Test
    void refusesADescriptorWithoutProfile() {
        Verdict verdict = validator.validate(request("suites:\n  - id: a\n", null, null, null, JAVA_JUNIT,
                Mode.VERIFY));

        assertThat(codes(verdict)).containsExactly(GradingContractProblem.PROFILE_MISSING);
        assertThat(verdict.problems().get(0).message()).contains("java21-junit");
    }

    @Test
    void refusesAProfileWhenNoToolchainServesTheLanguage() {
        DispatchExpectation none = new DispatchExpectation(true, null, "el lenguaje TypeScript");

        assertThat(codes(validator.validate(request(SPRING_GRADING, null, null, null, none, Mode.VERIFY))))
                .containsExactly(GradingContractProblem.PROFILE_UNRESOLVED);
    }

    @Test
    void skipsTheProfileOfAChallengeNoSandboxRunGrades() {
        assertThat(validator.validate(request(SPRING_GRADING, null, null, null, DispatchExpectation.notApplicable(),
                Mode.VERIFY)).satisfied()).isTrue();
    }

    @Test
    void reportsUnreadableInputsWithoutRunningTheChecks() {
        GradingContractProblem unreadable = new GradingContractProblem(GradingContractProblem.COMPOSITION_UNREADABLE,
                "x");

        Verdict verdict = validator.validate(new Request(SPRING_GRADING, null, null, null, JAVA_JUNIT,
                List.of(unreadable), Mode.NORMALIZE));

        assertThat(verdict.problems()).containsExactly(unreadable);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    @Test
    void aDerivedMappingDecidesEvenWhenOnlyOneComponentIsSelected() {
        String oneSelected = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: unit\n    points: 50\n";
        Request request = new Request(oneSelected, null,
                evaluation("{\"composition_version\":2,\"selected_components\":[\"api\"],\"components\":[]}"),
                composition(twoComponents()), null, List.of(), Mode.NORMALIZE, java.util.Map.of("unit", "web"));

        Verdict verdict = validator.validate(request);

        // The folder-derived map points the suite at a support component; the one-component rule would have
        // accepted it by assigning every suite to api.
        assertThat(codes(verdict)).contains(GradingContractProblem.COMPONENT_NOT_SELECTED);
    }

    private static Request request(String yaml, String previous, EvaluationDocument evaluation,
            CompositionDocument composition, DispatchExpectation dispatch, Mode mode) {
        return new Request(yaml, previous, evaluation, composition, dispatch, List.of(), mode);
    }

    private static List<String> codes(Verdict verdict) {
        return verdict.problems().stream().map(GradingContractProblem::code).toList();
    }

    static EvaluationDocument evaluation(String json) {
        return CompositionParser.parseEvaluation(json.getBytes(StandardCharsets.UTF_8)).document();
    }

    static CompositionDocument composition(String json) {
        return CompositionParser.parsePublic(json.getBytes(StandardCharsets.UTF_8)).document();
    }

    private static String twoSuites(String block) {
        return "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: unit\n    points: 50\n"
                + "  - id: ui\n    points: 50\n" + block;
    }

    private static EvaluationDocument twoSelected() {
        return new EvaluationDocument(2, List.of("api", "web"), List.of());
    }

    private static String twoComponents() {
        return CSHARP_COMPOSITION;
    }
}

