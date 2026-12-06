package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The scaffold sample of a language ({@code Main.java}, {@code Solution.cs})
 * is the path an answer key or a single-file solution may start from, but a
 * complete project is not required to keep it: any real nonblank production
 * source under the language source root satisfies completeness. Regression
 * for a Java/Spring template saved without {@code Main.java}, and the
 * mirrored C# case.
 */
class ChallengeMainSourceCompletenessRegressionTest {

    private static final String EDITOR_ROOT = "";

    private static final String JAVA_SOURCE_ROOT = "src/main/java/";

    private static final String CSHARP_SOURCE_ROOT = "src/Exercise/";

    private static WorkspaceFile file(String path) {
        return new WorkspaceFile(path, "content");
    }

    private static WorkspaceFile blank(String path) {
        return new WorkspaceFile(path, "   ");
    }

    private static List<WorkspaceFile> hiddenJava() {
        return new ArrayList<>(List.of(file("tests/grading.yml"),
                file("tests/src/test/java/ar/edu/utn/hidden/StudentServiceTest.java")));
    }

    private static List<WorkspaceFile> hiddenCSharp() {
        return new ArrayList<>(List.of(file("tests/grading.yml"),
                file("tests/hidden/StudentQueryTests.cs"), file("tests/hidden/HiddenTests.csproj"),
                file("tests/hidden/packages.lock.json")));
    }

    private static List<WorkspaceFile> completeCSharpWith(String source) {
        return new ArrayList<>(List.of(file("src/Exercise/Exercise.csproj"), file(source), file("README.md"),
                file("global.json"), file("NuGet.Config"), file("src/Exercise/packages.lock.json"),
                file("visible/VisibleTests.csproj"), file("visible/packages.lock.json"),
                file("visible/StudentServiceTests.cs")));
    }

    private static List<String> javaMissing(List<WorkspaceFile> main) {
        return ChallengeTemplateContent.missing(EDITOR_ROOT, main, hiddenJava(), JavaProjectLayout.INSTANCE);
    }

    private static List<String> cSharpMissing(List<WorkspaceFile> main) {
        return ChallengeTemplateContent.missing(EDITOR_ROOT, main, hiddenCSharp(), CSharpProjectLayout.INSTANCE);
    }

    @Test
    void acceptsAJavaSpringProjectWithApplicationAndServiceButNoScaffoldMainSource() {
        List<WorkspaceFile> main = List.of(file("src/main/java/ar/edu/utn/Application.java"),
                file("src/main/java/ar/edu/utn/StudentService.java"), file("pom.xml"), file("README.md"));

        assertThat(javaMissing(main)).isEmpty();
    }

    @Test
    void keepsAJavaProjectIncompleteWhenOnlyReferenceSourcesLiveUnderTheSourceRoot() {
        List<WorkspaceFile> main = List.of(file("src/main/java/ar/edu/utn/reference/StudentService.java"),
                file("pom.xml"), file("README.md"));

        assertThat(javaMissing(main)).contains(JAVA_SOURCE_ROOT);
    }

    @Test
    void keepsAJavaProjectIncompleteWhenOnlyTestSourcesLiveUnderTheSourceRoot() {
        List<WorkspaceFile> main = List.of(file("src/main/java/ar/edu/utn/StudentServiceTest.java"),
                file("src/main/java/ar/edu/utn/tests/Support.java"), file("pom.xml"), file("README.md"));

        assertThat(javaMissing(main)).contains(JAVA_SOURCE_ROOT);
    }

    @Test
    void aBlankJavaProductionSourceDoesNotCount() {
        List<WorkspaceFile> main = List.of(blank("src/main/java/ar/edu/utn/Application.java"),
                file("pom.xml"), file("README.md"));

        assertThat(javaMissing(main)).contains(JAVA_SOURCE_ROOT);
    }

    @Test
    void privateHiddenTestsDoNotSatisfyPublicProductionCompleteness() {
        List<WorkspaceFile> main = List.of(file("pom.xml"), file("README.md"));

        assertThat(javaMissing(main)).contains(JAVA_SOURCE_ROOT);
    }

    @Test
    void acceptsACSharpProductionSourceWithoutTheSolutionScaffoldSample() {
        assertThat(cSharpMissing(completeCSharpWith("src/Exercise/Program.cs"))).isEmpty();
    }

    @Test
    void doesNotAcceptCSharpTestOrReferenceSourcesAsProductionSources() {
        assertThat(cSharpMissing(completeCSharpWith("src/Exercise/tests/StudentServiceTests.cs")))
                .contains(CSHARP_SOURCE_ROOT);
        assertThat(cSharpMissing(completeCSharpWith("src/Exercise/reference/StudentService.cs")))
                .contains(CSHARP_SOURCE_ROOT);
        assertThat(cSharpMissing(completeCSharpWith("src/Exercise/StudentServiceTests.cs")))
                .contains(CSHARP_SOURCE_ROOT);
    }

    @Test
    void aBlankCSharpProductionSourceDoesNotCount() {
        List<WorkspaceFile> main = completeCSharpWith("src/Exercise/Program.cs");
        main.removeIf(candidate -> candidate.path().equals("src/Exercise/Program.cs"));
        main.add(blank("src/Exercise/Program.cs"));

        assertThat(cSharpMissing(main)).contains(CSHARP_SOURCE_ROOT);
    }

    @Test
    void keepsExactMainSourceCompletenessForUnaffectedLayouts() {
        List<WorkspaceFile> javascript = List.of(file("package.json"), file("README.md"),
                file("src/other.js"), file("tests/grading.yml"), file("tests/hidden/index.spec.js"));

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, javascript, javascript,
                JavaScriptProjectLayout.INSTANCE)).containsExactly("src/index.js");

        List<WorkspaceFile> complete = new ArrayList<>(javascript);
        complete.add(file("src/index.js"));
        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, complete, complete,
                JavaScriptProjectLayout.INSTANCE)).isEmpty();
    }

    @Test
    void keepsTheScaffoldSampleAsTheAnswerKeySourcePath() {
        ProjectLayout java = JavaProjectLayout.INSTANCE;
        ProjectLayout csharp = CSharpProjectLayout.INSTANCE;

        assertThat(java.mainSource()).isEqualTo("src/main/java/ar/edu/utn/Main.java");
        assertThat(csharp.mainSource()).isEqualTo("src/Exercise/Solution.cs");
    }
}
