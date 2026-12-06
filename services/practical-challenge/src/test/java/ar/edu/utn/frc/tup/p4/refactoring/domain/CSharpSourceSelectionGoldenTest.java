package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins what the C# layout declares and the only selection that applies it to an engine file list.
 * Phase 0 discovery: a normal C# attempt hands every frozen file to the engine, and the layout
 * filters only the refactoring analysis ({@code EvaluationService#staticFiles}). This test records
 * exactly what the layout considers a source, a test and a visible test today.
 */
class CSharpSourceSelectionGoldenTest {

    private static final ProjectLayout LAYOUT = CSharpProjectLayout.INSTANCE;

    @Test
    void theLayoutDeclaresTheCSharpProjectShape() {
        assertThat(LAYOUT.projectDescriptor()).isEqualTo("src/Exercise/Exercise.csproj");
        assertThat(LAYOUT.readme()).isEqualTo("README.md");
        assertThat(LAYOUT.mainSource()).isEqualTo("src/Exercise/Solution.cs");
        assertThat(LAYOUT.hiddenTestsRoot()).isEqualTo("tests/hidden");
        assertThat(LAYOUT.visibleTestsDirectory()).isEqualTo("visible");
        assertThat(LAYOUT.testSourceExtensions()).containsExactly("cs");
        assertThat(LAYOUT.testSourceNameEndings()).containsExactly("Test.cs", "Tests.cs");
        assertThat(LAYOUT.legacyStarterLayout()).isFalse();
        assertThat(LAYOUT.additionalRequiredFiles()).containsExactly("global.json", "NuGet.Config",
                "src/Exercise/packages.lock.json", "visible/VisibleTests.csproj", "visible/packages.lock.json");
        assertThat(LAYOUT.gradingFileRequired()).isTrue();
    }

    @Test
    void onlyDotCsFilesAreSourceFilesOfTheLayout() {
        assertThat(LAYOUT.isSourceFile("src/Exercise/Solution.cs")).isTrue();
        assertThat(LAYOUT.isSourceFile("visible/VisibleTests.cs")).isTrue();
        assertThat(LAYOUT.isSourceFile("src/Exercise/Exercise.csproj")).isFalse();
        assertThat(LAYOUT.isSourceFile("README.md")).isFalse();
    }

    @Test
    void theLayoutMarksFilesEndingInTestOrTestsAsStudentTestSources() {
        assertThat(LAYOUT.isTestSourceName("src/Exercise/MyTests.cs")).isTrue();
        assertThat(LAYOUT.isTestSourceName("src/Exercise/SmokeTest.cs")).isTrue();
        assertThat(LAYOUT.isTestSourceName("src/Exercise/Solution.cs")).isFalse();
    }

    @Test
    void theRefactoringSelectionKeepsStudentSourcesAndDropsVisibleAndHiddenTests() {
        List<String> selected = selectedPaths();

        // bin/ and obj/ are not excluded by the layout: a committed build output would reach the analysis.
        assertThat(selected).containsExactly(
                "src/Exercise/Solution.cs",
                "src/Exercise/Helper.cs",
                "src/Exercise/obj/Debug/net10.0/Generated.cs",
                "src/Exercise/bin/Debug/net10.0/Solution.cs");
    }

    @Test
    void theVisibleDirectoryAndTheHiddenTestRootAreExcludedEvenWithADotCsExtension() {
        assertThat(RefactoringSourceSet.isTestPath(LAYOUT, "visible/VisibleTests.cs")).isTrue();
        assertThat(RefactoringSourceSet.isTestPath(LAYOUT, "tests/hidden/HiddenTests.cs")).isTrue();
        assertThat(RefactoringSourceSet.isTestPath(LAYOUT, "src/Exercise/MyTests.cs")).isTrue();
        assertThat(RefactoringSourceSet.isTestPath(LAYOUT, "src/Exercise/obj/Debug/net10.0/Generated.cs")).isFalse();
        assertThat(RefactoringSourceSet.isTestPath(LAYOUT, "src/Exercise/bin/Debug/net10.0/Solution.cs")).isFalse();
        assertThat(RefactoringSourceSet.isTestPath(LAYOUT, "src/Exercise/Solution.cs")).isFalse();
    }

    private List<String> selectedPaths() {
        return RefactoringSourceSet.analysisSourceFiles(LAYOUT, submission()).stream()
                .map(SourceFile::getPath)
                .toList();
    }

    private List<SourceFile> submission() {
        return List.of(
                file("src/Exercise/Solution.cs"),
                file("src/Exercise/Helper.cs"),
                file("visible/VisibleTests.cs"),
                file("tests/hidden/HiddenTests.cs"),
                file("src/Exercise/MyTests.cs"),
                file("src/Exercise/obj/Debug/net10.0/Generated.cs"),
                file("src/Exercise/bin/Debug/net10.0/Solution.cs"),
                file("README.md"));
    }

    private static SourceFile file(String path) {
        return SourceFile.builder().path(path).content("// content").build();
    }
}
