package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** A JavaScript or TypeScript console component carries its own console stack, so the Sandbox grades it apart. */
class ConsoleStackPolicyTest {

    private static final ComponentStackPolicy POLICY = new ComponentStackPolicy(new WebStackAvailabilityService(
            WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
            new WebStackTemplateSources(Map.<String, WebStackSettings>of()::get,
                    (repository, commit, organization) -> List.of()),
            Map.<String, WebStackSettings>of()::get));

    @Test
    void theConsoleStackOfATechnologyIsTheOneTheContractDeclaresForIt() {
        assertThat(ComponentStackPolicy.consoleStackId("javascript")).contains("javascript-console");
        assertThat(ComponentStackPolicy.consoleStackId("typescript")).contains("typescript-console");
        assertThat(ComponentStackPolicy.consoleStackId("java")).contains("java-console");
        assertThat(ComponentStackPolicy.consoleStackId("csharp")).contains("csharp-console");
        assertThat(ComponentStackPolicy.consoleStackId("angular")).isEmpty();
        assertThat(ComponentStackPolicy.consoleStackId(null)).isEmpty();
    }

    @Test
    void aConsoleStackIsAcceptedOnAConsoleBackendOfItsTechnologyInAnyFolder() {
        Component scripts = console("scripts", "javascript", "javascript-console");

        assertThat(POLICY.problems(document(scripts))).isEmpty();
    }

    @Test
    void aConsoleStackOfAnotherTechnologyOrModeIsRefused() {
        Component wrongTechnology = console("scripts", "typescript", "javascript-console");
        Component wrongMode = new Component("web", "javascript", "node", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, "components/web", List.of(new Task("run", TaskKind.RUN)), List.of(),
                List.of(), "javascript-console", null);

        assertThat(POLICY.problems(document(wrongTechnology))).extracting(CompositionDiagnostic::code)
                .containsExactly("STACK_TECHNOLOGY_MISMATCH");
        assertThat(POLICY.problems(document(wrongMode))).extracting(CompositionDiagnostic::code)
                .contains("STACK_MODE_MISMATCH");
    }

    @Test
    void aStacklessConsoleBackendOfAScriptLanguageGetsItsConsoleStackWhenItIsUsable() {
        Component java = new Component("api", "java", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                "components/api", List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(), null, null);
        Component scripts = console("scripts", "typescript", null);

        Component stacked = ComponentStackPolicy.withUsableConsoleStack(scripts, List.of(java), POLICY::problems);

        assertThat(stacked.stackId()).isEqualTo("typescript-console");
        assertThat(stacked.tasks()).isEqualTo(scripts.tasks());
    }

    @Test
    void aScriptConsoleBackendOfTheLanguageOfTheChallengeIsLeftWithoutAStack() {
        Component scripts = console("scripts", "javascript", null);

        assertThat(ComponentStackPolicy.withUsableConsoleStack(scripts, List.of(), POLICY::problems, "javascript"))
                .isSameAs(scripts);
        assertThat(ComponentStackPolicy.withUsableConsoleStack(scripts, List.of(), POLICY::problems, "java")
                .stackId()).isEqualTo("javascript-console");
    }

    @Test
    void aStacklessJavaOrCsharpConsoleBackendOfAnotherLanguageGetsItsLegacyConsoleStack() {
        Component java = console("api", "java", null);
        Component csharp = console("tool", "csharp", null);

        assertThat(POLICY.problems(document(console("api", "java", "java-console")))).isEmpty();
        assertThat(POLICY.problems(document(console("tool", "csharp", "csharp-console")))).isEmpty();
        assertThat(ComponentStackPolicy.withUsableConsoleStack(java, List.of(csharp), POLICY::problems, "csharp")
                .stackId()).isEqualTo("java-console");
        assertThat(ComponentStackPolicy.withUsableConsoleStack(csharp, List.of(java), POLICY::problems, "java")
                .stackId()).isEqualTo("csharp-console");
    }

    @Test
    void aJavaOrCsharpConsoleBackendOfTheLanguageOfTheChallengeStaysWithoutAStack() {
        Component java = console("api", "java", null);
        Component csharp = console("tool", "csharp", null);

        assertThat(ComponentStackPolicy.withUsableConsoleStack(java, List.of(), POLICY::problems, "java"))
                .isSameAs(java);
        assertThat(ComponentStackPolicy.withUsableConsoleStack(csharp, List.of(), POLICY::problems, "csharp"))
                .isSameAs(csharp);
    }

    @Test
    void whatIsNotAConsoleBackendWithAConsoleStackIsLeftAsItIs() {
        Component java = new Component("api", "java", "java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE,
                "components/api", List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(), null, null);
        Component service = new Component("web", "javascript", "node", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, "components/web", List.of(new Task("run", TaskKind.RUN)), List.of(),
                List.of(), null, null);

        assertThat(ComponentStackPolicy.withUsableConsoleStack(java, List.of(), POLICY::problems)).isSameAs(java);
        assertThat(ComponentStackPolicy.withUsableConsoleStack(service, List.of(), POLICY::problems))
                .isSameAs(service);
    }

    @Test
    void theStackIsNotNamedWhenItWouldIntroduceAProblem() {
        Component scripts = console("scripts", "javascript", null);

        assertThat(ComponentStackPolicy.withUsableConsoleStack(scripts, List.of(),
                doc -> doc.components().stream().anyMatch(item -> item.stackId() != null)
                        ? List.of(new CompositionDiagnostic("STACK_UNAVAILABLE", "scripts", "no")) : List.of()))
                .isSameAs(scripts);
    }

    private static Component console(String id, String technology, String stackId) {
        return new Component(id, technology, technology, ExecutionFunction.BACKEND, ExecutionMode.CONSOLE,
                "components/" + id, List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(), stackId, null);
    }

    private static CompositionDocument document(Component... components) {
        return new CompositionDocument(2, 1, List.of(components));
    }
}
