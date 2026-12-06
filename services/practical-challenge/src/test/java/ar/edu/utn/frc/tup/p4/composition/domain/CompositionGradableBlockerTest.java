package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.HiddenTest;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A selected component no runner can grade blocks publication with {@code COMPONENT_NOT_GRADABLE}; the hidden tests
 * of a frontend follow the template convention {@code tests/hidden/**}/{@code *.test.{js,ts}}.
 */
class CompositionGradableBlockerTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static final List<Task> RUN = List.of(new Task("run", TaskKind.RUN));

    private static final List<Task> RUN_AND_TEST = List.of(new Task("run", TaskKind.RUN),
            new Task("test", TaskKind.TEST));

    private static Component api() {
        return new Component("api", "java", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, "api",
                RUN_AND_TEST, List.of(), List.of(), null, null);
    }

    private static Component frontend(String technology, List<Task> tasks, String stackId) {
        return new Component("web", technology, "node", ExecutionFunction.FRONTEND, ExecutionMode.BROWSER_DEV_SERVER,
                "web", tasks, List.of(), List.of(), stackId, null);
    }

    private static EvaluationDocument evaluation(List<String> selected) {
        return new EvaluationDocument(2, selected, List.of(new ComponentEvaluation("api", "api", List.of()),
                new ComponentEvaluation("web", "web", List.of())));
    }

    private static List<String> codes(List<CompositionDiagnostic> diagnostics) {
        return diagnostics.stream().map(CompositionDiagnostic::code).toList();
    }

    @Test
    void aSelectedAngularFrontendBlocksPublicationAndNothingElseChanges() {
        CompositionDocument document = new CompositionDocument(2, 1, List.of(api(), frontend("angular", RUN, null)));
        EvaluationDocument onlyApi = evaluation(List.of("api"));
        EvaluationDocument withWeb = evaluation(List.of("api", "web"));

        assertThat(CompositionValidator.publicationBlockers(document, onlyApi)).isEmpty();
        List<CompositionDiagnostic> blockers = CompositionValidator.publicationBlockers(document, withWeb);
        assertThat(blockers).extracting(CompositionDiagnostic::code, CompositionDiagnostic::componentId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("COMPONENT_NOT_GRADABLE", "web"));
        assertThat(blockers.get(0).message()).contains("no runner");
        assertThat(CompositionValidator.validate(document, withWeb, LIMITS))
                .isEqualTo(CompositionValidator.validate(document, onlyApi, LIMITS));
    }

    @Test
    void aSelectedFrontendThatDeclaresNoTestTaskBlocksPublication() {
        CompositionDocument document = new CompositionDocument(2, 1, List.of(api(),
                frontend("javascript", RUN, null)));

        assertThat(codes(CompositionValidator.publicationBlockers(document, evaluation(List.of("api", "web")))))
                .containsExactly("COMPONENT_NOT_GRADABLE");
    }

    @Test
    void gradableSelectedComponentsDoNotBlock() {
        CompositionDocument document = new CompositionDocument(2, 1, List.of(api(),
                frontend("typescript", RUN_AND_TEST, "typescript-frontend")));

        assertThat(CompositionValidator.publicationBlockers(document, evaluation(List.of("api", "web")))).isEmpty();
    }

    @Test
    void anUnselectedComponentIsNeverReportedAsNotGradable() {
        CompositionDocument document = new CompositionDocument(2, 1, List.of(api(), frontend("angular", RUN, null)));

        assertThat(CompositionValidator.publicationBlockers(document, evaluation(List.of("api")))).isEmpty();
        assertThat(CompositionValidator.publicationBlockers(document, null)).isNotEmpty()
                .extracting(CompositionDiagnostic::code).doesNotContain("COMPONENT_NOT_GRADABLE");
    }

    @Test
    void aFrontendHiddenTestMustLiveUnderTestsHiddenAndBeAVitestFile() {
        CompositionDocument document = new CompositionDocument(2, 1, List.of(api(),
                frontend("javascript", RUN_AND_TEST, "javascript-frontend")));
        EvaluationDocument conventional = new EvaluationDocument(2, List.of("api", "web"), List.of(
                new ComponentEvaluation("web", "web", List.of(new HiddenTest("cart", "test",
                        "tests/components/web/tests/hidden/cart.test.js")))));
        EvaluationDocument elsewhere = new EvaluationDocument(2, List.of("api", "web"), List.of(
                new ComponentEvaluation("web", "web", List.of(new HiddenTest("cart", "test",
                        "tests/components/web/src/cart.test.js")))));

        assertThat(CompositionValidator.validate(document, conventional, LIMITS)).isEmpty();
        assertThat(CompositionValidator.validate(document, elsewhere, LIMITS))
                .extracting(CompositionDiagnostic::code, CompositionDiagnostic::componentId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("COMPONENT_TEST_INVALID", "web"));
        assertThat(CompositionValidator.validate(document, elsewhere, LIMITS).get(0).message())
                .contains("tests/components/web/tests/hidden/");
    }

    @Test
    void aBackendHiddenTestKeepsItsPreviousRule() {
        CompositionDocument document = new CompositionDocument(2, 1, List.of(api()));
        EvaluationDocument java = new EvaluationDocument(2, List.of("api"), List.of(new ComponentEvaluation("api",
                "api", List.of(new HiddenTest("orders", "test",
                        "tests/components/api/src/test/java/OrdersTest.java")))));

        assertThat(CompositionValidator.validate(document, java, LIMITS)).isEmpty();
        assertThat(CompositionValidator.publicationBlockers(document, java)).isEmpty();
    }
}
