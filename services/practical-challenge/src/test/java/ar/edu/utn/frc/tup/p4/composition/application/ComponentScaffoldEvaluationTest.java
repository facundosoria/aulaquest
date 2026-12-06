package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldIntent;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Adding a component to a challenge whose private evaluation exists also proposes its entry in that evaluation, so
 * what the editor shows is what the save commits and the new component is graded once it has a suite.
 */
class ComponentScaffoldEvaluationTest {

    private static final TemplateSource JAVA = TemplateSource.of("Org/base-template", "a".repeat(40), "");

    private static final Chosen BACKEND = new Chosen("java", ExecutionMode.CONSOLE);

    private static final Set<String> DRAFT_PATHS = Set.of(".tpi/composition.json", "pom.xml",
            "src/main/java/Main.java", "frontend/package.json");

    /** What the professor wrote: the backend is selected with a hidden test, the frontend is support. */
    private static final String PROFESSOR_EVALUATION = """
            {
              "composition_version": 2,
              "selected_components": ["api"],
              "components": [
                {"component_id": "api", "source_root": ".", "hidden_tests": [
                  {"id": "orders", "task": "test", "path": "tests/components/api/src/test/java/OrdersTest.java"}]},
                {"component_id": "web", "source_root": "frontend", "hidden_tests": []}
              ]
            }
            """;

    private static ScaffoldProposal add(String name, String evaluation, CompositionLimits limits) {
        return new ComponentScaffoldPlanner(limits).plan(new ComponentScaffoldPlanner.PlanContext(
                new ScaffoldIntent("java", ExecutionFunction.BACKEND, name, "components/" + name),
                CompositionParserTest.fixture("java-angular-v1-isomorphic.json"), DRAFT_PATHS, BACKEND, JAVA,
                () -> List.of(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"),
                document -> List.of(), evaluation, null, null));
    }

    private static Optional<EvaluationDocument> proposedEvaluation(ScaffoldProposal proposal) {
        return proposal.files().stream().filter(file -> EvaluationDocument.PATH.equals(file.path())).findFirst()
                .map(file -> CompositionParser.parseEvaluation(file.content().getBytes(StandardCharsets.UTF_8))
                        .document());
    }

    @Test
    void anAddedComponentIsSelectedWithItsSourceRootWhenTheSelectionHasRoom() {
        ScaffoldProposal proposal = add("orders", PROFESSOR_EVALUATION, new CompositionLimits(6));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).extracting(WorkspaceFile::path)
                .startsWith(".tpi/composition.json", EvaluationDocument.PATH);
        EvaluationDocument evaluation = proposedEvaluation(proposal).orElseThrow();
        assertThat(evaluation.selectedComponents()).containsExactly("api", "orders");
        assertThat(evaluation.components()).extracting(ComponentEvaluation::componentId)
                .containsExactly("api", "web", "orders");
        assertThat(evaluation.components().get(2))
                .isEqualTo(new ComponentEvaluation("orders", "components/orders", List.of()));
        assertThat(proposal.warnings()).isEmpty();
        assertThat(proposal.diagnostics()).isEmpty();
    }

    @Test
    void anAddedComponentIsASupportComponentWithAWarningWhenTheSelectionIsFull() {
        ScaffoldProposal proposal = add("orders", PROFESSOR_EVALUATION, new CompositionLimits(6, 1, 1));

        assertThat(proposal.proposed()).isTrue();
        EvaluationDocument evaluation = proposedEvaluation(proposal).orElseThrow();
        assertThat(evaluation.selectedComponents()).containsExactly("api");
        assertThat(evaluation.components()).contains(new ComponentEvaluation("orders", "components/orders",
                List.of()));
        assertThat(proposal.warnings()).extracting(ScaffoldDiagnostic::code, ScaffoldDiagnostic::componentId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("COMPONENT_NOT_SELECTED", "orders"));
        assertThat(proposal.warnings().get(0).message()).contains("app.composition.max-selected-components");
    }

    @Test
    void aChallengeWithoutEvaluationGetsOneThatSelectsTheRootAndTheAddedComponent() {
        ScaffoldProposal proposal = add("orders", null, new CompositionLimits(6));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).extracting(WorkspaceFile::path)
                .startsWith(".tpi/composition.json", EvaluationDocument.PATH);
        EvaluationDocument evaluation = proposedEvaluation(proposal).orElseThrow();
        assertThat(evaluation.selectedComponents()).containsExactly("api", "orders");
        assertThat(evaluation.components()).containsExactly(new ComponentEvaluation("api", ".", List.of()),
                new ComponentEvaluation("web", "frontend", List.of()),
                new ComponentEvaluation("orders", "components/orders", List.of()));
        assertThat(proposal.warnings()).isEmpty();
    }

    @Test
    void aNonGradableComponentIsAddedAsSupportWithTheWarning() {
        ScaffoldProposal proposal = new ComponentScaffoldPlanner(new CompositionLimits(6)).plan(
                new ComponentScaffoldPlanner.PlanContext(new ScaffoldIntent("angular", ExecutionFunction.FRONTEND,
                        "site", "components/site"),
                        CompositionParserTest.fixture("java-angular-v1-isomorphic.json"), DRAFT_PATHS,
                        new Chosen("node", ExecutionMode.BROWSER_DEV_SERVER), JAVA,
                        () -> List.of(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"),
                        document -> List.of(), null, null, null));

        assertThat(proposal.proposed()).isTrue();
        EvaluationDocument evaluation = proposedEvaluation(proposal).orElseThrow();
        assertThat(evaluation.selectedComponents()).containsExactly("api");
        assertThat(evaluation.components()).extracting(ComponentEvaluation::componentId)
                .containsExactly("api", "web", "site");
        assertThat(proposal.warnings()).extracting(ScaffoldDiagnostic::code, ScaffoldDiagnostic::componentId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("COMPONENT_NOT_SELECTED", "site"));
    }

    @Test
    void whatTheProfessorWroteIsKeptEntryByEntry() {
        EvaluationDocument before = CompositionParser.parseEvaluation(
                PROFESSOR_EVALUATION.getBytes(StandardCharsets.UTF_8)).document();

        EvaluationDocument after = proposedEvaluation(add("orders", PROFESSOR_EVALUATION,
                new CompositionLimits(6))).orElseThrow();

        assertThat(after.compositionVersion()).isEqualTo(before.compositionVersion());
        assertThat(after.components().subList(0, 2)).isEqualTo(before.components());
        assertThat(after.selectedComponents().subList(0, 1)).isEqualTo(before.selectedComponents());
    }

    @Test
    void anEntryTheProfessorAlreadyWroteForTheComponentIsNeverOverwritten() {
        String declared = PROFESSOR_EVALUATION.replace("\"source_root\": \"frontend\", \"hidden_tests\": []}",
                "\"source_root\": \"frontend\", \"hidden_tests\": []},\n"
                        + "    {\"component_id\": \"orders\", \"source_root\": \"components/orders\","
                        + " \"hidden_tests\": []}");

        ScaffoldProposal proposal = add("orders", declared, new CompositionLimits(6));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).extracting(WorkspaceFile::path).doesNotContain(EvaluationDocument.PATH);
    }

    @Test
    void anUnreadableEvaluationIsLeftForTheProfessorToRepair() {
        ScaffoldProposal proposal = add("orders", "{\"composition_version\": 2, \"unknown\": true}",
                new CompositionLimits(6));

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).extracting(WorkspaceFile::path).doesNotContain(EvaluationDocument.PATH);
    }
}
