package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.PlanContext;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldIntent;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The rows of the live composition matrix of 2026-11-09, replayed on the scaffold planner with the stack policy of
 * the bundled contract: a component is selected for evaluation exactly when a runner can grade it. Valid backends
 * stay proposed and selected, JavaScript and TypeScript frontends are selected only when their frontend stack is
 * available, an Angular frontend is a support component with a warning, and the components the challenge already
 * had are never touched.
 */
class FrontendGradableSelectionTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String NAME = "extra";

    /** A Java console backend and an Angular frontend: the shape of every challenge created without a stack. */
    private static final String CONSOLE_DRAFT = CompositionParserTest.fixture("java-angular-v1-isomorphic.json");

    private static final String CONSOLE_EVALUATION = """
            {"composition_version": 2, "selected_components": ["api"], "components": [
              {"component_id": "api", "source_root": ".", "hidden_tests": []},
              {"component_id": "web", "source_root": "frontend", "hidden_tests": []}]}
            """;

    /** A Spring Boot backend: the shape of every challenge created with a web stack. */
    private static final String STACK_DRAFT = """
            {"composition_version": 2, "catalog_version": 1, "components": [
              {"id": "api", "technology_id": "java", "runtime_ref": "java", "function": "BACKEND",
               "mode": "HTTP_SERVICE", "root": "components/api",
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": [], "stack_id": "spring-boot"}]}
            """;

    private static final String STACK_EVALUATION = """
            {"composition_version": 2, "selected_components": ["api"], "components": [
              {"component_id": "api", "source_root": "components/api", "hidden_tests": []}]}
            """;

    /** One row of the matrix: what the professor adds and whether it must be graded. */
    record Row(String technology, ExecutionFunction function, String stackId, ExecutionMode chosenMode,
            boolean frontendStacksAvailable, boolean selected, String expectedStack) {

        @Override
        public String toString() {
            return technology + " " + function + (stackId == null ? "" : " " + stackId) + " " + chosenMode
                    + (function == ExecutionFunction.FRONTEND ? frontendStacksAvailable ? " (frontend stacks on)"
                            : " (frontend stacks off)" : "");
        }
    }

    static Stream<Arguments> matrix() {
        List<Row> rows = new ArrayList<>();
        for (boolean frontendStacks : List.of(true, false)) {
            rows.add(new Row("java", ExecutionFunction.BACKEND, null, ExecutionMode.CONSOLE, frontendStacks, true,
                    "java-console"));
            rows.add(new Row("java", ExecutionFunction.BACKEND, null, ExecutionMode.HTTP_SERVICE, frontendStacks,
                    true, null));
            rows.add(new Row("java", ExecutionFunction.BACKEND, "spring-boot", ExecutionMode.HTTP_SERVICE,
                    frontendStacks, true, "spring-boot"));
            rows.add(new Row("java", ExecutionFunction.BACKEND, "spring-boot-jpa-h2", ExecutionMode.HTTP_SERVICE,
                    frontendStacks, true, "spring-boot-jpa-h2"));
            rows.add(new Row("csharp", ExecutionFunction.BACKEND, null, ExecutionMode.CONSOLE, frontendStacks, true,
                    "csharp-console"));
            rows.add(new Row("csharp", ExecutionFunction.BACKEND, null, ExecutionMode.HTTP_SERVICE, frontendStacks,
                    true, null));
            rows.add(new Row("csharp", ExecutionFunction.BACKEND, "aspnet-core", ExecutionMode.HTTP_SERVICE,
                    frontendStacks, true, "aspnet-core"));
            rows.add(new Row("csharp", ExecutionFunction.BACKEND, "aspnet-core-efcore-sqlite",
                    ExecutionMode.HTTP_SERVICE, frontendStacks, true, "aspnet-core-efcore-sqlite"));
            rows.add(new Row("javascript", ExecutionFunction.BACKEND, null, ExecutionMode.CONSOLE, frontendStacks,
                    true, "javascript-console"));
            rows.add(new Row("javascript", ExecutionFunction.FRONTEND, null, ExecutionMode.BROWSER_DEV_SERVER,
                    frontendStacks, frontendStacks, frontendStacks ? "javascript-frontend" : null));
            rows.add(new Row("typescript", ExecutionFunction.FRONTEND, null, ExecutionMode.BROWSER_DEV_SERVER,
                    frontendStacks, frontendStacks, frontendStacks ? "typescript-frontend" : null));
            rows.add(new Row("angular", ExecutionFunction.FRONTEND, null, ExecutionMode.BROWSER_DEV_SERVER,
                    frontendStacks, false, null));
        }
        List<Arguments> arguments = new ArrayList<>();
        for (Row row : rows) {
            arguments.add(Arguments.of("console challenge", CONSOLE_DRAFT, CONSOLE_EVALUATION, row));
            arguments.add(Arguments.of("spring-boot challenge", STACK_DRAFT, STACK_EVALUATION, row));
        }
        return arguments.stream();
    }

    private static ComponentStackPolicy policy(boolean frontendStacks) {
        Map<String, WebStackSettings> settings = new HashMap<>();
        settings.put("spring-boot", new WebStackSettings(true, "java21-spring", "org/spring", SHA));
        settings.put("spring-boot-jpa-h2", new WebStackSettings(true, "java21-spring", "org/spring-h2", SHA));
        settings.put("aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "org/aspnet", SHA));
        settings.put("aspnet-core-efcore-sqlite", new WebStackSettings(true, "dotnet10-mstest", "org/efcore",
                SHA));
        if (frontendStacks) {
            settings.put("javascript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
            settings.put("typescript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
        }
        return new ComponentStackPolicy(new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get));
    }

    private static ScaffoldProposal add(String draft, String evaluation, Row row) {
        String root = row.stackId() == null ? NAME : ComponentStackPolicy.rootOf(NAME);
        String runtime = switch (row.technology()) {
            case "java" -> "java";
            case "csharp" -> "dotnet";
            default -> "node";
        };
        return new ComponentScaffoldPlanner(new CompositionLimits(6)).plan(new PlanContext(
                new ScaffoldIntent(row.technology(), row.function(), NAME, root, false, row.stackId()), draft,
                Set.of(CompositionDocument.PATH, "pom.xml"), new Chosen(runtime, row.chosenMode()),
                TemplateSource.of("Org/template", SHA, ""),
                () -> List.of(new WorkspaceFile("package.json", "{}")), List.of(),
                policy(row.frontendStacksAvailable())::problems, evaluation, null, null));
    }

    private static CompositionDocument composition(ScaffoldProposal proposal) {
        return CompositionParser.parsePublic(proposal.files().get(0).content().getBytes(StandardCharsets.UTF_8))
                .document();
    }

    private static EvaluationDocument evaluation(ScaffoldProposal proposal) {
        return proposal.files().stream().filter(file -> EvaluationDocument.PATH.equals(file.path())).findFirst()
                .map(file -> CompositionParser.parseEvaluation(file.content().getBytes(StandardCharsets.UTF_8))
                        .document()).orElseThrow();
    }

    @ParameterizedTest(name = "{0}: {3}")
    @MethodSource("matrix")
    void aComponentIsSelectedExactlyWhenARunnerCanGradeIt(String challenge, String draft, String draftEvaluation,
            Row row) {
        ScaffoldProposal proposal = add(draft, draftEvaluation, row);

        if (STACK_DRAFT.equals(draft) && row.chosenMode() == ExecutionMode.HTTP_SERVICE) {
            // The challenge already runs its one HTTP service: a second one is refused, as it was before.
            assertThat(proposal.proposed()).isFalse();
            assertThat(proposal.diagnostics()).extracting(ScaffoldDiagnostic::code)
                    .containsOnly("STACK_MULTI_SERVICE_UNAVAILABLE");
            return;
        }
        assertThat(proposal.diagnostics()).isEmpty();
        assertThat(proposal.proposed()).isTrue();
        CompositionDocument before = CompositionParser.parsePublic(draft.getBytes(StandardCharsets.UTF_8))
                .document();
        CompositionDocument after = composition(proposal);
        assertThat(after.components().subList(0, before.components().size())).isEqualTo(before.components());
        Component added = after.components().get(after.components().size() - 1);
        assertThat(added.id()).isEqualTo(NAME);
        assertThat(added.stackId()).isEqualTo(row.expectedStack());
        assertThat(added.tasks()).extracting(Task::kind).containsExactlyElementsOf(
                row.function() == ExecutionFunction.FRONTEND && row.expectedStack() == null
                        ? List.of(TaskKind.RUN) : List.of(TaskKind.RUN, TaskKind.TEST));

        EvaluationDocument previous = CompositionParser.parseEvaluation(
                draftEvaluation.getBytes(StandardCharsets.UTF_8)).document();
        EvaluationDocument proposed = evaluation(proposal);
        assertThat(proposed.components().subList(0, previous.components().size()))
                .isEqualTo(previous.components());
        assertThat(proposed.components().get(proposed.components().size() - 1))
                .isEqualTo(new ComponentEvaluation(NAME, added.root(), List.of()));
        if (row.selected()) {
            assertThat(proposed.selectedComponents()).containsExactly("api", NAME);
            assertThat(proposal.warnings()).isEmpty();
        } else {
            assertThat(proposed.selectedComponents()).containsExactly("api");
            assertThat(proposal.warnings()).extracting(ScaffoldDiagnostic::code, ScaffoldDiagnostic::componentId)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("COMPONENT_NOT_SELECTED", NAME));
            assertThat(proposal.warnings().get(0).message())
                    .contains("angular".equals(row.technology()) ? "no runner" : "no frontend stack");
        }
    }
}
