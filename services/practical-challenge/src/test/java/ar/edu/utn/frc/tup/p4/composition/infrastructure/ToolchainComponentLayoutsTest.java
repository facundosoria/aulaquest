package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The required files come from the selected toolchain layout, public files only. */
class ToolchainComponentLayoutsTest {

    private final ToolchainComponentLayouts layouts = new ToolchainComponentLayouts();

    @Test
    void anAngularFrontendRequiresItsComposedProjectLayout() {
        assertThat(layouts.requiredFiles("angular", ExecutionFunction.FRONTEND)).containsExactly(
                "package.json", "src/app.component.ts", "package-lock.json", "angular.json",
                "tsconfig.json", "tsconfig.app.json", "proxy.conf.js", "src/main.ts");
    }

    @Test
    void aTypeScriptFrontendRequiresItsFrameworkFreeProjectLayout() {
        assertThat(layouts.requiredFiles("typescript", ExecutionFunction.FRONTEND)).containsExactly(
                "package.json", "src/main.ts", "package-lock.json", "index.html", "vite.config.ts",
                "tsconfig.json", "vitest.config.ts");
    }

    @Test
    void javascriptUsesDifferentLayoutsForBackendAndFrontend() {
        assertThat(layouts.requiredFiles("javascript", ExecutionFunction.BACKEND)).containsExactly(
                "package.json", "src/index.js");
        assertThat(layouts.requiredFiles("javascript", ExecutionFunction.FRONTEND)).containsExactly(
                "package.json", "src/index.js", "package-lock.json", "index.html", "src/style.css",
                "vitest.config.js");
    }

    @Test
    void javaAndCsharpBackendsRequireOnlyPublicFiles() {
        assertThat(layouts.requiredFiles("java", ExecutionFunction.BACKEND)).contains("pom.xml")
                .allSatisfy(path -> assertThat(path).doesNotStartWith("tests/").isNotEqualTo("grading.yml"));
        assertThat(layouts.requiredFiles("csharp", ExecutionFunction.BACKEND))
                .allSatisfy(path -> assertThat(path).doesNotStartWith("tests/").isNotEqualTo("grading.yml"));
    }

    @Test
    void aStackTemplateRequiresOnlyTheProjectDescriptorOfItsTechnology() {
        assertThat(layouts.stackRequiredFiles("java", ExecutionFunction.BACKEND)).containsExactly("pom.xml");
        assertThat(layouts.stackRequiredFiles("csharp", ExecutionFunction.BACKEND))
                .containsExactly("src/Exercise/Exercise.csproj");
        assertThat(layouts.stackRequiredFiles("cobol", ExecutionFunction.BACKEND)).isEmpty();
    }

    @Test
    void unsupportedTechnologyFunctionPairsNeverAcquireALayout() {        assertThat(layouts.requiredFiles("java", ExecutionFunction.FRONTEND)).hasSize(1)
                .allSatisfy(path -> assertThat(path).startsWith("<no layout"));
        assertThat(layouts.requiredFiles("angular", ExecutionFunction.BACKEND)).hasSize(1)
                .allSatisfy(path -> assertThat(path).startsWith("<no layout"));
        assertThat(layouts.requiredFiles("typescript", ExecutionFunction.BACKEND)).hasSize(1)
                .allSatisfy(path -> assertThat(path).startsWith("<no layout"));
        assertThat(layouts.requiredFiles("csharp", ExecutionFunction.FRONTEND)).hasSize(1)
                .allSatisfy(path -> assertThat(path).startsWith("<no layout"));
        assertThat(layouts.requiredFiles("static", ExecutionFunction.FRONTEND)).hasSize(1)
                .allSatisfy(path -> assertThat(path).startsWith("<no layout"));
        assertThat(layouts.requiredFiles("cobol", ExecutionFunction.BACKEND)).hasSize(1);
    }
}
