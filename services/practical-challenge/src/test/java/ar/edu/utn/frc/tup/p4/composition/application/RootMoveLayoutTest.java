package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class RootMoveLayoutTest {

    private static final String TARGET = "components/app";

    private static Component component(String technology, ExecutionFunction function) {
        return new Component("app", technology, "runtime", function, ExecutionMode.CONSOLE, ".", List.of(), List.of(),
                List.of(), null, null);
    }

    private static Optional<String> destination(String path, Component moving) {
        return RootMoveLayout.destination(path, TARGET, moving, List.of());
    }

    @Test
    void theJavaHiddenTestsFollowTheProjectIntoItsPrivateFolder() {
        assertThat(destination("tests/src/test/java/ar/Hidden.java", component("java", ExecutionFunction.BACKEND)))
                .contains("tests/components/app/src/test/java/ar/Hidden.java");
    }

    @Test
    void theCSharpPrivateProjectFollowsTheProjectIntoItsPrivateFolder() {
        assertThat(destination("tests/hidden/HiddenTests.csproj", component("csharp", ExecutionFunction.BACKEND)))
                .contains("tests/components/app/hidden/HiddenTests.csproj");
    }

    @Test
    void theJavaScriptAndTypeScriptBackendHiddenTestsFollowTheProject() {
        assertThat(destination("tests/hidden/a.test.js", component("javascript", ExecutionFunction.BACKEND)))
                .contains("tests/components/app/hidden/a.test.js");
        assertThat(destination("tests/hidden/a.test.ts", component("typescript", ExecutionFunction.BACKEND)))
                .contains("tests/components/app/hidden/a.test.ts");
    }

    @Test
    void aFrontendKeepsItsHiddenTestsBelowTheTestsRootOfTheComponent() {
        assertThat(destination("tests/hidden/a.test.ts", component("typescript", ExecutionFunction.FRONTEND)))
                .contains("tests/components/app/tests/hidden/a.test.ts");
    }

    @Test
    void thePrivateDescriptorAndTheEvaluationStayWhereTheyAre() {
        Component java = component("java", ExecutionFunction.BACKEND);
        assertThat(destination("tests/grading.yml", java)).isEmpty();
        assertThat(destination("tests/composition-evaluation.json", java)).isEmpty();
    }

    @Test
    void thePublicProjectFilesMoveButTheRepositoryMetadataStays() {
        Component java = component("javascript", ExecutionFunction.BACKEND);
        assertThat(destination("package.json", java)).contains("components/app/package.json");
        assertThat(destination("src/index.js", java)).contains("components/app/src/index.js");
        assertThat(destination("README.md", java)).contains("components/app/README.md");
        assertThat(destination("LICENSE", java)).isEmpty();
        assertThat(destination(".gitignore", java)).isEmpty();
        assertThat(destination(".tpi/composition.json", java)).isEmpty();
        assertThat(destination(".github/workflows/ci.yml", java)).isEmpty();
    }

    @Test
    void aFolderOfAnotherComponentStaysWhereItIs() {
        Component other = new Component("web", "typescript", "runtime", ExecutionFunction.FRONTEND,
                ExecutionMode.CONSOLE, "frontend", List.of(), List.of(), List.of(), null, null);
        assertThat(RootMoveLayout.destination("frontend/package.json", TARGET,
                component("java", ExecutionFunction.BACKEND), List.of(other))).isEmpty();
    }
}
