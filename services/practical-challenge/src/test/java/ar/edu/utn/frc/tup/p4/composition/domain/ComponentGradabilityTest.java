package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A component is gradable only when it declares a TEST task and a runner grades its technology. */
class ComponentGradabilityTest {

    private static final List<Task> RUN_AND_TEST = List.of(new Task("run", TaskKind.RUN),
            new Task("test", TaskKind.TEST));

    private static Component component(String technology, ExecutionFunction function, List<Task> tasks,
            String stackId) {
        ExecutionMode mode = function == ExecutionFunction.FRONTEND ? ExecutionMode.BROWSER_DEV_SERVER
                : ExecutionMode.CONSOLE;
        return new Component("part", technology, "node", function, mode, "part", tasks, List.of(), List.of(),
                stackId, null);
    }

    @ParameterizedTest
    @CsvSource({"java,true", "csharp,true", "javascript,true", "typescript,true", "angular,false", "sql-query,false",
            "h2,false", "python,false"})
    void onlyTheTechnologiesARunnerGradesHaveOne(String technology, boolean expected) {
        assertThat(ComponentGradability.hasRunner(technology)).isEqualTo(expected);
    }

    @Test
    void aBackendWithATestTaskOfATechnologyWithARunnerIsGradable() {
        for (String technology : List.of("java", "csharp", "javascript", "typescript")) {
            assertThat(ComponentGradability.whyNotGradable(component(technology, ExecutionFunction.BACKEND,
                    RUN_AND_TEST, null))).as(technology).isEmpty();
        }
    }

    @Test
    void aComponentWithoutATestTaskIsNotGradableAndSaysSo() {
        Component runOnly = component("java", ExecutionFunction.BACKEND, List.of(new Task("run", TaskKind.RUN)),
                null);

        assertThat(ComponentGradability.isGradable(runOnly)).isFalse();
        assertThat(ComponentGradability.whyNotGradable(runOnly)).get().asString().contains("no TEST task");
        assertThat(ComponentGradability.testTask(runOnly)).isEmpty();
        assertThat(ComponentGradability.testTask(component("java", ExecutionFunction.BACKEND, RUN_AND_TEST, null)))
                .contains("test");
    }

    @Test
    void anAngularFrontendHasNoRunnerEvenWithATestTask() {
        Component angular = component("angular", ExecutionFunction.FRONTEND, RUN_AND_TEST, null);

        assertThat(ComponentGradability.whyNotGradable(angular)).get().asString().contains("no runner");
    }

    @Test
    void aJavaScriptOrTypeScriptFrontendIsGradableOnlyWithItsFrontendStack() {
        Component withoutStack = component("javascript", ExecutionFunction.FRONTEND, RUN_AND_TEST, null);
        Component withStack = component("typescript", ExecutionFunction.FRONTEND, RUN_AND_TEST,
                "typescript-frontend");

        assertThat(ComponentGradability.whyNotGradable(withoutStack)).get().asString()
                .contains("no frontend stack");
        assertThat(ComponentGradability.isGradable(withStack)).isTrue();
    }

    @Test
    void theHiddenTestsOfAFrontendFollowTheTemplateConvention() {
        Component web = new Component("web", "javascript", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, "web", RUN_AND_TEST, List.of(), List.of(), "javascript-frontend", null);

        assertThat(ComponentGradability.isFrontendHiddenTestPath(web,
                "tests/components/web/tests/hidden/cart.test.js")).isTrue();
        assertThat(ComponentGradability.isFrontendHiddenTestPath(web,
                "tests/components/web/tests/hidden/deep/cart.test.ts")).isTrue();
        assertThat(ComponentGradability.isFrontendHiddenTestPath(web,
                "tests/components/web/hidden/cart.test.js")).isFalse();
        assertThat(ComponentGradability.isFrontendHiddenTestPath(web,
                "tests/components/web/tests/hidden/cart.spec.ts")).isFalse();
        assertThat(ComponentGradability.isFrontendHiddenTestPath(web,
                "tests/components/other/tests/hidden/cart.test.js")).isFalse();
    }

    @Test
    void aFrontendRunsItsTestsOnlyWithItsFrontendStack() {
        assertThat(ComponentGradability.defaultTasks(ExecutionFunction.FRONTEND, "javascript", null))
                .containsExactly(new Task("run", TaskKind.RUN));
        assertThat(ComponentGradability.defaultTasks(ExecutionFunction.FRONTEND, "javascript", "javascript-frontend"))
                .containsExactly(new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST));
        assertThat(ComponentGradability.defaultTasks(ExecutionFunction.FRONTEND, "angular", "javascript-frontend"))
                .containsExactly(new Task("run", TaskKind.RUN));
        assertThat(ComponentGradability.defaultTasks(ExecutionFunction.BACKEND, "java", null)).containsExactly(
                new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST));
    }
}
