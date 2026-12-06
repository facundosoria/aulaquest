package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the Phase 0 baseline of the C# engine input: the filter the server applies to a frozen
 * submission before the engine sees it. {@link WorkspaceService#getFrozenSubmissionFiles} keeps every
 * file of the editor snapshot except the hidden suite, so there is no extension glob and no
 * generated-folder filter in that path; {@code bin/} and {@code obj/} are kept out of the repository
 * by the template .gitignore and INV-005, not by this filter. A C# analyzer must apply
 * {@link CSharpProjectLayout} itself. Phase A and B must not change these values silently.
 */
class CSharpEngineInputGoldenTest {

    /** The editor root the frozen submission is read from; the C# template lives at the repository root. */
    private static final String EDITOR_ROOT = "";

    /** Files of a C# attempt that reach the engine, including the visible test project. */
    private static final List<String> DELIVERED_TO_ENGINE = List.of(
            "README.md",
            "global.json",
            "NuGet.Config",
            "src/Exercise/Exercise.csproj",
            "src/Exercise/packages.lock.json",
            "src/Exercise/Solution.cs",
            "visible/AdditionTests.cs",
            "visible/VisibleTests.csproj");

    /** Files of a C# attempt the engine never sees: the hidden suite and the grading descriptor. */
    private static final List<String> KEPT_FROM_ENGINE = List.of(
            "tests/grading.yml",
            "tests/hidden/AdditionTests.cs",
            "tests/hidden/HiddenTests.csproj",
            "grading.yml");

    @Test
    void theSubmissionFilterDeliversTheStudentTreeAndTheVisibleTestsAndDropsTheHiddenSuite() {
        assertThat(DELIVERED_TO_ENGINE).allMatch(path -> !WorkspaceService.isHiddenTestPath(path, EDITOR_ROOT));
        assertThat(KEPT_FROM_ENGINE).allMatch(path -> WorkspaceService.isHiddenTestPath(path, EDITOR_ROOT));
    }

    @Test
    void theSubmissionFilterKeepsGeneratedFoldersSoTheAnalyzerMustFilterByExtension() {
        List<String> generated = List.of(
                "src/Exercise/bin/Debug/net10.0/Exercise.dll",
                "src/Exercise/obj/Debug/net10.0/Exercise.dll",
                "src/Exercise/obj/Debug/net10.0/Generated.cs",
                "visible/bin/Debug/net10.0/VisibleTests.dll");

        assertThat(generated).noneMatch(path -> WorkspaceService.isHiddenTestPath(path, EDITOR_ROOT));
        assertThat(CSharpProjectLayout.INSTANCE.isSourceFile("src/Exercise/obj/Debug/net10.0/Generated.cs"))
                .isTrue();
    }
}
