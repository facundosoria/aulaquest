package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What composition version 1 graded implicitly, written down as the private evaluation a composition that version 1
 * cannot express needs.
 */
class ImplicitEvaluationTest {

    private static final List<Task> RUN_AND_TEST = List.of(new Task("run", TaskKind.RUN),
            new Task("test", TaskKind.TEST));

    private static final String GRADING = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: students\n"
            + "    name: Students\n    points: 60\n  - id: extras\n    name: Extras\n    points: 40\n";

    private static Component rootJava(List<Task> tasks) {
        return new Component("api", "java", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, ".", tasks,
                List.of(), List.of(), null, null);
    }

    private static Component angular() {
        return new Component("web", "angular", "node", ExecutionFunction.FRONTEND, ExecutionMode.BROWSER_DEV_SERVER,
                "frontend", List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(), null, null);
    }

    private static CompositionDocument of(Component... components) {
        return new CompositionDocument(CompositionDocument.VERSION, 1, List.of(components));
    }

    @Test
    void aRootConsoleProjectIsSelectedWithSourceRootDot() {
        EvaluationDocument evaluation = ImplicitEvaluation.of(of(rootJava(RUN_AND_TEST))).orElseThrow();

        assertThat(evaluation.compositionVersion()).isEqualTo(CompositionDocument.VERSION);
        assertThat(evaluation.selectedComponents()).containsExactly("api");
        assertThat(evaluation.components()).containsExactly(new ComponentEvaluation("api", ".", List.of()));
    }

    @Test
    void aLegacyFrontendIsASupportEntry() {
        EvaluationDocument evaluation = ImplicitEvaluation.of(of(rootJava(RUN_AND_TEST), angular())).orElseThrow();

        assertThat(evaluation.selectedComponents()).containsExactly("api");
        assertThat(evaluation.components()).containsExactly(new ComponentEvaluation("api", ".", List.of()),
                new ComponentEvaluation("web", "frontend", List.of()));
    }

    @Test
    void aCompositionVersionOneCannotExpressYieldsNothing() {
        Component second = new Component("orders", "java", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                "components/orders", RUN_AND_TEST, List.of(), List.of(), null, null);

        assertThat(ImplicitEvaluation.of(of(rootJava(RUN_AND_TEST), second))).isEmpty();
    }

    @Test
    void aRootThatNoRunnerGradesYieldsNothing() {
        assertThat(ImplicitEvaluation.of(of(rootJava(List.of(new Task("run", TaskKind.RUN))))))
                .as("no TEST task").isEmpty();
    }

    @Test
    void everySuiteIsMappedToTheRootComponent() {
        String graded = ImplicitEvaluation.gradingWith(GRADING, "api").orElseThrow();

        GradingDescriptor descriptor = GradingDescriptor.read(graded).descriptor().orElseThrow();
        assertThat(descriptor.suiteToComponent()).isEqualTo(Map.of("students", "api", "extras", "api"));
        assertThat(graded).startsWith(GRADING.trim());
    }

    @Test
    void aDescriptorWithAMappingOrWithoutSuitesIsLeftAlone() {
        assertThat(ImplicitEvaluation.gradingWith(GRADING + "suite_to_component:\n  students: api\n  extras: api\n",
                "api")).isEqualTo(Optional.empty());
        assertThat(ImplicitEvaluation.gradingWith("schemaVersion: 1\nprofile: java21-junit\n", "api")).isEmpty();
        assertThat(ImplicitEvaluation.gradingWith(null, "api")).isEmpty();
    }

    private static Component rootFrontend(String technologyId, String stackId, List<Task> tasks) {
        return new Component("web", technologyId, "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, ".", tasks, List.of(), List.of(), stackId, null);
    }

    private static String json(Component... components) {
        return ComponentScaffoldPlanner.write(of(components));
    }

    private static Component only(String compositionJson) {
        return CompositionParser.parsePublic(compositionJson.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .document().components().get(0);
    }

    private static final List<Task> RUN_ONLY = List.of(new Task("run", TaskKind.RUN));

    @ParameterizedTest(name = "{0}")
    @CsvSource({"javascript,javascript-frontend", "typescript,typescript-frontend"})
    void aStacklessRootFrontendGetsItsFrontendStackAndATestTaskAndNothingElse(String technology, String stack) {
        Component before = rootFrontend(technology, null, RUN_ONLY);

        Component after = only(ImplicitEvaluation.withRootFrontendStack(json(before), null, document -> List.of()));

        assertThat(after.stackId()).isEqualTo(stack);
        assertThat(after.tasks()).containsExactly(new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST));
        assertThat(new Component(after.id(), after.technologyId(), after.runtimeRef(), after.function(),
                after.mode(), after.root(), before.tasks(), after.dependsOn(), after.tests(), null, null))
                .isEqualTo(before);
    }

    @Test
    void theRootFrontendIsLeftAloneWhenNothingAppliesOrTheStackIntroducesAProblem() {
        String stackless = json(rootFrontend("javascript", null, RUN_ONLY));

        assertThat(ImplicitEvaluation.withRootFrontendStack(stackless, "{}", document -> List.of()))
                .as("the draft has an evaluation").isEqualTo(stackless);
        assertThat(ImplicitEvaluation.withRootFrontendStack(stackless, null, document -> document.components().stream()
                .anyMatch(component -> component.stackId() != null) ? List.of(new CompositionDiagnostic("STACK_X",
                        "web", "no")) : List.of())).as("the stack check refuses it").isEqualTo(stackless);
        String stacked = json(rootFrontend("javascript", "javascript-frontend", RUN_AND_TEST));
        assertThat(ImplicitEvaluation.withRootFrontendStack(stacked, null, document -> List.of()))
                .as("already stacked").isEqualTo(stacked);
        String angular = json(new Component("web", "angular", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, ".", RUN_ONLY, List.of(), List.of(), null, null));
        assertThat(ImplicitEvaluation.withRootFrontendStack(angular, null, document -> List.of()))
                .as("angular has no frontend stack").isEqualTo(angular);
        String paired = json(rootJava(RUN_AND_TEST), angular());
        assertThat(ImplicitEvaluation.withRootFrontendStack(paired, null, document -> List.of()))
                .as("not the only component").isEqualTo(paired);
        String nested = json(new Component("web", "javascript", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, "frontend", RUN_ONLY, List.of(), List.of(), null, null));
        assertThat(ImplicitEvaluation.withRootFrontendStack(nested, null, document -> List.of()))
                .as("not in the root").isEqualTo(nested);
        assertThat(ImplicitEvaluation.withRootFrontendStack(null, null, document -> List.of())).isNull();
        assertThat(ImplicitEvaluation.withRootFrontendStack("{", null, document -> List.of())).isEqualTo("{");
    }

    @Test
    void aRootFrontendWithItsStackIsSelectedByTheImpliedEvaluation() {
        Component web = rootFrontend("javascript", "javascript-frontend", RUN_AND_TEST);

        EvaluationDocument evaluation = ImplicitEvaluation.of(of(web)).orElseThrow();

        assertThat(evaluation.selectedComponents()).containsExactly("web");
        assertThat(evaluation.components()).containsExactly(new ComponentEvaluation("web", ".", List.of()));
        assertThat(ImplicitEvaluation.of(of(rootFrontend("javascript", null, RUN_ONLY)))).isEmpty();
    }

    @Test
    void aStacklessAngularRootFrontendIsNotImplied() {
        Component angular = new Component("web", "angular", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, ".", RUN_ONLY, List.of(), List.of(), null, null);

        assertThat(ImplicitEvaluation.of(of(angular))).isEmpty();
    }

    @Test
    void theImpliedEvaluationOfAnAddExistsOnlyWhenTheRootProjectMoves() {
        Component second = new Component("orders", "java", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                "components/orders", RUN_AND_TEST, List.of(), List.of(), null, null);
        CompositionDocument current = of(rootJava(RUN_AND_TEST));

        assertThat(ImplicitEvaluation.whenTheRootMoves(current, of(rootJava(RUN_AND_TEST), angular())))
                .as("version 1 still expresses it, so nothing moves").isEmpty();
        assertThat(ImplicitEvaluation.whenTheRootMoves(current, of(rootJava(RUN_AND_TEST), second)))
                .contains(ImplicitEvaluation.of(current).orElseThrow());
    }
}
