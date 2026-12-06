package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The public test source root of a language accepts the tests a professor or
 * student adds in any package, while the scaffold example and the private
 * roots keep their own rules. Regression for a Java public test saved under
 * {@code src/test/java/ar/edu/utn/student/}.
 */
class PublicTestSourceRootRegressionTest {

    private static final String EDITOR_ROOT = "";

    private static WorkspaceFile file(String path) {
        return new WorkspaceFile(path, "content");
    }

    private static List<String> misplaced(String editorRoot, List<WorkspaceFile> files, ProjectLayout layout) {
        return ChallengeTemplateContent.misplacedTestSources(editorRoot, files, layout);
    }

    @Test
    void acceptsAJavaPublicTestInAnArbitraryStudentPackage() {
        List<WorkspaceFile> files = List.of(
                file("src/test/java/ar/edu/utn/student/StudentServiceVisibleTest.java"));

        assertTrue(misplaced(EDITOR_ROOT, files, JavaProjectLayout.INSTANCE).isEmpty());
    }

    @Test
    void acceptsJavaPublicTestsAndHelpersInAnyPackageUnderTheTestSourceRoot() {
        List<WorkspaceFile> files = List.of(
                file("src/test/java/com/acme/deep/StudentServiceVisibleTest.java"),
                file("src/test/java/ar/edu/utn/student/StudentFixture.java"),
                file("src/test/java/org/sample/util/Assertions.java"));

        assertTrue(misplaced(EDITOR_ROOT, files, JavaProjectLayout.INSTANCE).isEmpty());
    }

    @Test
    void keepsTheVisibleScaffoldAndThePrivateRootsOnTheirOwnRules() {
        List<WorkspaceFile> accepted = List.of(
                file("src/test/java/ar/edu/utn/visible/PublicCaseTest.java"),
                file("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java"),
                file("tests/private/LegacyTest.java"));
        List<WorkspaceFile> rejected = List.of(
                file("src/main/java/ar/edu/utn/LeakedTest.java"),
                file("src/test/java/ar/edu/utn/hidden/HiddenTest.java"),
                file("src/test/java/ar/edu/utn/hidden/HiddenFixture.java"));

        assertTrue(misplaced(EDITOR_ROOT, accepted, JavaProjectLayout.INSTANCE).isEmpty());
        assertEquals(List.of("src/main/java/ar/edu/utn/LeakedTest.java",
                "src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                "src/test/java/ar/edu/utn/hidden/HiddenFixture.java"),
                misplaced(EDITOR_ROOT, rejected, JavaProjectLayout.INSTANCE));
    }

    @Test
    void protectsPrivateJavaPathsFromThePublicBranch() {
        assertTrue(WorkspaceService.isHiddenTestPath("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", ""));
        assertTrue(WorkspaceService.isHiddenTestPath("src/test/java/ar/edu/utn/hidden/HiddenTest.java", ""));
        assertFalse(WorkspaceService.isHiddenTestPath(
                "src/test/java/ar/edu/utn/student/StudentServiceVisibleTest.java", ""));
    }

    @Test
    void keepsCSharpVisibleTestsPublicAndRejectsTestsVisibleOnThePrivateBranch() {
        List<WorkspaceFile> accepted = List.of(
                file("visible/VisibleTests.csproj"),
                file("visible/StudentServiceTests.cs"),
                file("tests/hidden/StudentQueryTests.cs"));

        assertTrue(misplaced(EDITOR_ROOT, accepted, CSharpProjectLayout.INSTANCE).isEmpty());
        List<WorkspaceFile> rejected = new ArrayList<>(accepted);
        rejected.add(file("tests/visible/StudentServiceTests.cs"));
        assertEquals(List.of("tests/visible/StudentServiceTests.cs"),
                misplaced(EDITOR_ROOT, rejected, CSharpProjectLayout.INSTANCE));
    }

    @Test
    void keepsJavaScriptVisibleTestsPublicAndRejectsTestsOutsideThePublicRoot() {
        List<WorkspaceFile> accepted = List.of(
                file("visible/index.test.js"),
                file("tests/hidden/index.spec.js"));

        assertTrue(misplaced(EDITOR_ROOT, accepted, JavaScriptProjectLayout.INSTANCE).isEmpty());
        List<WorkspaceFile> rejected = new ArrayList<>(accepted);
        rejected.add(file("src/index.test.js"));
        rejected.add(file("tests/visible/leak.test.js"));
        assertEquals(List.of("src/index.test.js", "tests/visible/leak.test.js"),
                misplaced(EDITOR_ROOT, rejected, JavaScriptProjectLayout.INSTANCE));
    }

    @Test
    void separatesTheAllowedPublicTestRootFromTheVisibleScaffold() {
        assertEquals("src/test/java", JavaProjectLayout.INSTANCE.publicTestsRoot());
        assertEquals("src/test/java/ar/edu/utn/visible", JavaProjectLayout.INSTANCE.visibleTestsDirectory());
        assertEquals("visible", CSharpProjectLayout.INSTANCE.publicTestsRoot());
        assertEquals("visible", JavaScriptProjectLayout.INSTANCE.publicTestsRoot());
    }

    @Test
    void resolvesThePublicRootUnderANonBlankEditorRoot() {
        assertTrue(misplaced("template", List.of(
                file("template/src/test/java/ar/edu/utn/student/StudentServiceVisibleTest.java")),
                JavaProjectLayout.INSTANCE).isEmpty());
        assertEquals(List.of("other/src/test/java/ar/edu/utn/student/StudentServiceVisibleTest.java"),
                misplaced("template", List.of(
                        file("other/src/test/java/ar/edu/utn/student/StudentServiceVisibleTest.java")),
                        JavaProjectLayout.INSTANCE));
        assertTrue(misplaced("template", List.of(
                file("template/tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java")),
                JavaProjectLayout.INSTANCE).isEmpty());
        assertTrue(misplaced("template", List.of(
                file("template/src/Exercise/Solution.cs"), file("template/visible/StudentServiceTests.cs"),
                file("template/tests/hidden/StudentQueryTests.cs")), CSharpProjectLayout.INSTANCE).isEmpty());
        assertTrue(misplaced("template", List.of(
                file("template/src/index.js"), file("template/visible/index.test.js"),
                file("template/tests/hidden/index.spec.js")), JavaScriptProjectLayout.INSTANCE).isEmpty());
    }
}
