package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.*;

class RefactoringDraftSnapshotTest {
    static Stream<ProjectLayout> layouts() {
        return Stream.of(JavaProjectLayout.INSTANCE, JavaScriptProjectLayout.INSTANCE);
    }

    private List<WorkspaceFile> files(ProjectLayout layout) {
        return new ArrayList<>(List.of(
                new WorkspaceFile(layout.projectDescriptor(), "draft descriptor"),
                new WorkspaceFile(layout.mainSource(), "draft source"),
                new WorkspaceFile(layout.hiddenTestsRoot() + "/ChangedTest." + layout.testSourceExtensions().iterator().next(),
                        "unsaved test"),
                new WorkspaceFile("tests/grading.yml", "draft grading"),
                new WorkspaceFile("tests/refactoring.yml", """
                        schema_version: 1
                        type: REFACTORING
                        behavior:
                          require_all_regression_tests_pass: true
                        maintainability:
                          require_improvement: true
                          complexity:
                            min_improvement_pct: 10
                          style:
                            max_regression_pct: 0
                        """)));
    }

    @ParameterizedTest
    @MethodSource("layouts")
    void capturesUnsavedTestsAndConfigurationWithoutMixingThemIntoTheProject(ProjectLayout layout) {
        var files = files(layout);
        var snapshot = RefactoringDraftSnapshot.of(layout, files);
        files.clear();
        assertThat(snapshot.project()).extracting(WorkspaceFile::path)
                .containsExactly(layout.projectDescriptor(), layout.mainSource());
        assertThat(snapshot.tests()).extracting(WorkspaceFile::content).contains("unsaved test", "draft grading");
        assertThatThrownBy(() -> snapshot.tests().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @MethodSource("layouts")
    void rejectsDuplicateAndUnsafePaths(ProjectLayout layout) {
        var files = files(layout);
        files.add(files.getFirst());
        assertThatThrownBy(() -> RefactoringDraftSnapshot.of(layout, files)).isInstanceOf(IllegalArgumentException.class);
        files.removeLast();
        files.add(new WorkspaceFile("../outside", "content"));
        assertThatThrownBy(() -> RefactoringDraftSnapshot.of(layout, files)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @MethodSource("layouts")
    void refusesAnIncompleteDraftInsteadOfReadingSavedTests(ProjectLayout layout) {
        var files = files(layout);
        files.removeIf(file -> file.path().startsWith(layout.hiddenTestsRoot()));
        assertThatThrownBy(() -> RefactoringDraftSnapshot.of(layout, files)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsTheTypeScriptDraftWithItsCompilerConfiguration() {
        var files = files(TypeScriptProjectLayout.INSTANCE);
        files.add(new WorkspaceFile("tsconfig.json", "{}"));

        var snapshot = RefactoringDraftSnapshot.of(TypeScriptProjectLayout.INSTANCE, files);

        assertThat(snapshot.project()).extracting(WorkspaceFile::path).contains("tsconfig.json");
    }

    @Test
    void refusesTheTypeScriptDraftWithoutItsCompilerConfiguration() {
        var files = files(TypeScriptProjectLayout.INSTANCE);

        assertThatThrownBy(() -> RefactoringDraftSnapshot.of(TypeScriptProjectLayout.INSTANCE, files))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tsconfig.json");
    }

    @Test
    void acceptsTheCSharpDraftWithItsPrivateProjectAndLocks() {
        var files = csharpFiles();

        var snapshot = RefactoringDraftSnapshot.of(CSharpProjectLayout.INSTANCE, files);

        assertThat(snapshot.tests()).extracting(WorkspaceFile::path)
                .contains("tests/hidden/HiddenTests.csproj", "tests/hidden/packages.lock.json");
    }

    @Test
    void refusesTheCSharpDraftWithoutItsPrivateProject() {
        var files = csharpFiles();
        files.removeIf(file -> file.path().equals("tests/hidden/HiddenTests.csproj"));

        assertThatThrownBy(() -> RefactoringDraftSnapshot.of(CSharpProjectLayout.INSTANCE, files))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tests/hidden/HiddenTests.csproj");
    }

    @Test
    void acceptsTheDescriptorUnderTheBackendComponentRoot() {
        var files = files(JavaProjectLayout.INSTANCE);
        files.removeIf(file -> file.path().equals(JavaProjectLayout.INSTANCE.projectDescriptor()));
        files.add(new WorkspaceFile("components/api/" + JavaProjectLayout.INSTANCE.projectDescriptor(),
                "draft descriptor"));
        files.add(new WorkspaceFile("components/api/" + JavaProjectLayout.INSTANCE.mainSource(), "draft source"));

        var snapshot = RefactoringDraftSnapshot.of(JavaProjectLayout.INSTANCE, "components/api", files);

        assertThat(snapshot.project()).extracting(WorkspaceFile::path)
                .contains("components/api/" + JavaProjectLayout.INSTANCE.projectDescriptor());
        assertThat(snapshot.tests()).extracting(WorkspaceFile::path)
                .containsExactlyInAnyOrder("tests/grading.yml", "tests/refactoring.yml",
                        JavaProjectLayout.INSTANCE.hiddenTestsRoot() + "/ChangedTest.java");
    }

    @Test
    void acceptsAPrivateRegressionTestUnderTheBackendComponentRoot() {
        var files = files(JavaProjectLayout.INSTANCE);
        files.removeIf(file -> file.path().equals(JavaProjectLayout.INSTANCE.projectDescriptor()));
        files.removeIf(file -> file.path().equals(JavaProjectLayout.INSTANCE.mainSource()));
        files.removeIf(file -> file.path().startsWith(JavaProjectLayout.INSTANCE.hiddenTestsRoot()));
        files.add(new WorkspaceFile("components/api/" + JavaProjectLayout.INSTANCE.projectDescriptor(),
                "draft descriptor"));
        files.add(new WorkspaceFile("components/api/" + JavaProjectLayout.INSTANCE.mainSource(), "draft source"));
        files.add(new WorkspaceFile(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/ChangedTest.java", "unsaved test"));

        var snapshot = RefactoringDraftSnapshot.of(JavaProjectLayout.INSTANCE, "components/api", files);

        assertThat(snapshot.tests()).extracting(WorkspaceFile::path)
                .contains("tests/components/api/src/test/java/ar/edu/utn/hidden/ChangedTest.java");
    }

    @Test
    void refusesAStackDraftWhosePrivateTestFolderOnlyHasTheComponentCode() {
        var files = files(JavaProjectLayout.INSTANCE);
        files.removeIf(file -> file.path().equals(JavaProjectLayout.INSTANCE.projectDescriptor()));
        files.removeIf(file -> file.path().equals(JavaProjectLayout.INSTANCE.mainSource()));
        files.removeIf(file -> file.path().startsWith(JavaProjectLayout.INSTANCE.hiddenTestsRoot()));
        files.add(new WorkspaceFile("components/api/" + JavaProjectLayout.INSTANCE.projectDescriptor(),
                "draft descriptor"));
        files.add(new WorkspaceFile("components/api/" + JavaProjectLayout.INSTANCE.mainSource(), "draft source"));

        assertThatThrownBy(() -> RefactoringDraftSnapshot.of(JavaProjectLayout.INSTANCE, "components/api", files))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("private regression test");
    }

    @Test
    void refusesAStackDraftWithoutAProductionSource() {
        var files = files(JavaProjectLayout.INSTANCE);
        files.removeIf(file -> file.path().equals(JavaProjectLayout.INSTANCE.projectDescriptor()));
        files.removeIf(file -> file.path().equals(JavaProjectLayout.INSTANCE.mainSource()));
        files.add(new WorkspaceFile("components/api/" + JavaProjectLayout.INSTANCE.projectDescriptor(),
                "draft descriptor"));

        assertThatThrownBy(() -> RefactoringDraftSnapshot.of(JavaProjectLayout.INSTANCE, "components/api", files))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("production source");
    }

    @Test
    void refusesAStackDraftWithoutTheBackendDescriptor() {
        var files = files(JavaProjectLayout.INSTANCE);
        files.removeIf(file -> file.path().equals(JavaProjectLayout.INSTANCE.projectDescriptor()));

        assertThatThrownBy(() -> RefactoringDraftSnapshot.of(JavaProjectLayout.INSTANCE, "components/api", files))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("components/api/" + JavaProjectLayout.INSTANCE.projectDescriptor());
    }

    private List<WorkspaceFile> csharpFiles() {
        return new ArrayList<>(List.of(
                new WorkspaceFile("src/Exercise/Exercise.csproj", "draft descriptor"),
                new WorkspaceFile("src/Exercise/Solution.cs", "draft source"),
                new WorkspaceFile("global.json", "{}"),
                new WorkspaceFile("NuGet.Config", "<configuration/>"),
                new WorkspaceFile("src/Exercise/packages.lock.json", "{}"),
                new WorkspaceFile("visible/VisibleTests.csproj", "<Project/>"),
                new WorkspaceFile("visible/packages.lock.json", "{}"),
                new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/hidden/packages.lock.json", "{}"),
                new WorkspaceFile("tests/hidden/AdditionTests.cs", "class AdditionTests {}"),
                new WorkspaceFile("tests/grading.yml", "draft grading"),
                new WorkspaceFile("tests/refactoring.yml", """
                        schema_version: 1
                        type: REFACTORING
                        behavior:
                          require_all_regression_tests_pass: true
                        maintainability:
                          require_improvement: true
                          complexity:
                            min_improvement_pct: 10
                          style:
                            max_regression_pct: 0
                        """)));
    }
}
