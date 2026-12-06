package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.MisplacedTestSourceException;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChallengeTemplateContentTest {

    private static final String EDITOR_ROOT = "";

    private static final String MAIN = path(ChallengeTemplateContent.MAIN_SOURCE_FILE);

    private static final String JAVA_SOURCE_ROOT = "src/main/java/";

    private static final String POM = path(ChallengeTemplateContent.POM_FILE);

    private static final String README = path(ChallengeTemplateContent.README_FILE);

    private static final String PUBLIC_CASES_DIRECTORY = path(ChallengeTemplateContent.PUBLIC_CASES_DIRECTORY);

    private static final String PUBLIC_CASE = "tests/public/SumaParesTest.java";

    private static final String GRADING_FILE = "tests/grading.yml";

    private static final String RESERVED_CASE = "tests/src/test/java/ar/edu/utn/hidden/ReservedTest.java";

    @Test
    void reportsNothingMissingWhenTheContentIsCompleteWithoutPublicTests() {
        List<String> missing = ChallengeTemplateContent.missing(EDITOR_ROOT, completeContent());

        assertThat(missing).isEmpty();
    }

    @Test
    void reportsAMissingProductionSourceRoot() {
        List<WorkspaceFile> files = without(completeContent(), MAIN);

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files)).containsExactly(JAVA_SOURCE_ROOT);
    }

    @Test
    void reportsABlankProductionSource() {
        List<WorkspaceFile> files = replacing(completeContent(), MAIN, "   ");

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files)).containsExactly(JAVA_SOURCE_ROOT);
    }

    @Test
    void reportsAMissingPom() {
        List<WorkspaceFile> files = without(completeContent(), POM);

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files))
                .containsExactly(POM);
    }

    @Test
    void reportsAMissingReadme() {
        List<WorkspaceFile> files = without(completeContent(), README);

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files))
                .containsExactly(README);
    }

    @Test
    void acceptsOptionalPublicTestsAtTheAgreedMavenLayout() {
        List<WorkspaceFile> files = completeContent();
        files.add(new WorkspaceFile(PUBLIC_CASE, "package ar.edu.utn.public; class SumaParesTest {}"));

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files)).isEmpty();
        assertThat(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, files)).isEmpty();
    }

    @Test
    void allowsHiddenTestHelpersOnlyWithinTheTestsBranchWrapper() {
        assertThat(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, List.of(
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenHelper.java", "class HiddenHelper {}"),
                new WorkspaceFile("src/test/java/ar/edu/utn/visible/PublicTest.java", "class PublicTest {}"))))
                .isEmpty();
    }

    @Test
    void requiresTheSandboxGradingWrapperFile() {
        List<WorkspaceFile> files = without(completeContent(), GRADING_FILE);

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files)).containsExactly(GRADING_FILE);
    }

    @Test
    void doesNotCountAReservedCaseAsAPublicOne() {
        List<WorkspaceFile> files = without(completeContent(), RESERVED_CASE);

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files))
                .containsExactly(RESERVED_CASE.substring(0, RESERVED_CASE.lastIndexOf('/') + 1));
    }

    @Test
    void doesNotCountANonJavaFileAsAPublicTest() {
        List<WorkspaceFile> files = without(completeContent(), RESERVED_CASE);
        files.add(new WorkspaceFile(PUBLIC_CASES_DIRECTORY + "/notes.md", "notes about the tests"));

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files))
                .containsExactly(RESERVED_CASE.substring(0, RESERVED_CASE.lastIndexOf('/') + 1));
    }

    @Test
    void flagsATestSourceOutsideTheTestsTree() {
        List<String> misplaced = ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/MainTest.java", "class MainTest {}"),
                new WorkspaceFile("src/test/java/ar/edu/utn/hidden/HiddenHelper.java", "class HiddenHelper {}"),
                new WorkspaceFile(PUBLIC_CASE, "class SumaParesTest {}")));

        assertThat(misplaced).containsExactly("src/main/java/ar/edu/utn/MainTest.java",
                "src/test/java/ar/edu/utn/hidden/HiddenHelper.java");
    }

    @Test
    void acceptsAPublicHelperUnderTheWidenedJavaTestSourceRoot() {
        assertThat(ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT, List.of(
                new WorkspaceFile("src/test/java/ar/edu/utn/support/PublicHelper.java", "class PublicHelper {}"))))
                .isEmpty();
    }

    @Test
    void usesANonBlankEditorRootDirectly() {
        assertThat(ChallengeTemplateContent.legacyEditorRoot("template", List.of())).isEqualTo("template");
        assertThat(ChallengeTemplateContent.isTestsContent("template", "template/tests/public/CaseTest.java"))
                .isTrue();
        assertThat(ChallengeTemplateContent.isTestsContent("template",
                "template/src/main/java/ar/edu/utn/Main.java")).isFalse();
        assertThat(ChallengeTemplateContent.toTestsBranchPath("template", "template/tests/grading.yml"))
                .isEqualTo("tests/grading.yml");
    }

    @Test
    void infersTheLegacyTemplateRootFromTheFileLayout() {
        assertThat(ChallengeTemplateContent.legacyEditorRoot("",
                List.of(new WorkspaceFile("template/consigna.md", "statement")))).isEqualTo("template");
        assertThat(ChallengeTemplateContent.legacyEditorRoot("",
                List.of(new WorkspaceFile("template/starter/Main.java", "class Main {}")))).isEqualTo("template");
        assertThat(ChallengeTemplateContent.legacyEditorRoot("", completeContent())).isEmpty();
    }

    @Test
    void mapsHiddenAndOrdinaryTestsBranchPathsBackToTheEditor() {
        assertThat(ChallengeTemplateContent.toEditorPath("", "src/test/java/ar/edu/utn/hidden/ReservedTest.java"))
                .isEqualTo("tests/src/test/java/ar/edu/utn/hidden/ReservedTest.java");
        assertThat(ChallengeTemplateContent.toEditorPath("", "grading.yml")).isEqualTo("tests/grading.yml");
        assertThat(ChallengeTemplateContent.toEditorPath("template", "tests/public/SumaParesTest.java"))
                .isEqualTo("template/tests/public/SumaParesTest.java");
    }

    @Test
    void reportsTheLegacyMissingStatementAndStarter() {
        List<WorkspaceFile> barelyStarted = List.of(
                new WorkspaceFile("template/tests/public/SumaTest.java", "class SumaTest {}"));

        assertThat(ChallengeTemplateContent.missing("template", barelyStarted))
                .containsExactly("template/consigna.md", "template/starter/");
    }

    @Test
    void reportsTheLegacyStarterWhenOnlyTheStatementIsThere() {
        List<WorkspaceFile> statementOnly = List.of(new WorkspaceFile("template/consigna.md", "# Challenge"));

        assertThat(ChallengeTemplateContent.missing("template", statementOnly)).contains("template/starter/");
    }

    private static List<WorkspaceFile> completeContent() {
        return new ArrayList<>(List.of(
                new WorkspaceFile(MAIN, "package ar.edu.utn; class Main {}"),
                new WorkspaceFile(POM, "<project/>"),
                new WorkspaceFile(README, "# Challenge"),
                new WorkspaceFile(GRADING_FILE, "# fixture only; no Sandbox settings asserted"),
                new WorkspaceFile(RESERVED_CASE, "class ReservedTest {}")));
    }

    private static List<WorkspaceFile> without(List<WorkspaceFile> files, String path) {
        return new ArrayList<>(files.stream().filter(file -> !path.equals(file.path())).toList());
    }

    private static List<WorkspaceFile> replacing(List<WorkspaceFile> files, String path, String content) {
        List<WorkspaceFile> replaced = without(files, path);
        replaced.add(new WorkspaceFile(path, content));
        return replaced;
    }

    private static String path(String relativeToEditorRoot) {
        return EDITOR_ROOT.isBlank() ? relativeToEditorRoot : EDITOR_ROOT + "/" + relativeToEditorRoot;
    }

    @Test
    void routesTheTestsTreeAndTheGradingFileToTheTestsBranch() {
        assertThat(ChallengeTemplateContent.isTestsContent(EDITOR_ROOT, PUBLIC_CASE)).isTrue();
        assertThat(ChallengeTemplateContent.isTestsContent(EDITOR_ROOT, RESERVED_CASE)).isTrue();
        assertThat(ChallengeTemplateContent.isTestsContent(EDITOR_ROOT, path(ChallengeTemplateContent.GRADING_FILE)))
                .isTrue();
    }

    @Test
    void keepsTheStarterAndTheStatementOnTheMainBranch() {
        assertThat(ChallengeTemplateContent.isTestsContent(EDITOR_ROOT, path(ChallengeTemplateContent.MAIN_SOURCE_FILE))).isFalse();
        assertThat(ChallengeTemplateContent.isTestsContent(EDITOR_ROOT, path(ChallengeTemplateContent.STATEMENT_FILE))).isFalse();
        assertThat(ChallengeTemplateContent.isTestsContent(EDITOR_ROOT, null)).isFalse();
    }

    @Test
    void doesNotRouteAGradingFileOutsideTheEditorRootAsTests() {
        assertThat(ChallengeTemplateContent.isTestsContent(EDITOR_ROOT, "grading.yml")).isFalse();
        assertThat(ChallengeTemplateContent.isTestsContent(EDITOR_ROOT, "template/starter/grading.yml")).isFalse();
    }

    @Test
    void mapsTheTestsContentToTheRootOfTheTestsBranchAndBack() {
        assertThat(ChallengeTemplateContent.toTestsBranchPath(EDITOR_ROOT, "tests/public/SumaParesTest.java"))
                .isEqualTo("tests/public/SumaParesTest.java");
        assertThat(ChallengeTemplateContent.toTestsBranchPath(EDITOR_ROOT, "tests/grading.yml"))
                .isEqualTo("tests/grading.yml");
        assertThat(ChallengeTemplateContent.toEditorPath(EDITOR_ROOT, "tests/public/SumaParesTest.java"))
                .isEqualTo(PUBLIC_CASE);
    }

    @Test
    void readsOnlyTheTestsTreeAndTheGradingFileFromTheTestsBranch() {
        assertThat(ChallengeTemplateContent.isTestsBranchPath("tests/public/SumaParesTest.java")).isTrue();
        assertThat(ChallengeTemplateContent.isTestsBranchPath("grading.yml")).isTrue();
        assertThat(ChallengeTemplateContent.isTestsBranchPath("template/starter/Main.java")).isFalse();
        assertThat(ChallengeTemplateContent.isTestsBranchPath(null)).isFalse();
    }
    @Test
    void namesTheVisibleTestsDirectoryOfTheSelectedLayout() {
        assertThat(ChallengeTemplateContent.visibleTestDirectories(EDITOR_ROOT, JavaProjectLayout.INSTANCE,
                FrontendKind.NONE)).containsExactly("src/test/java/ar/edu/utn/visible");
        assertThat(ChallengeTemplateContent.visibleTestDirectories(EDITOR_ROOT, CSharpProjectLayout.INSTANCE,
                FrontendKind.NONE)).containsExactly("visible");
    }

    @Test
    void addsTheFrontendVisibleTestsDirectoryWhenTheChallengeDeclaresAFrontend() {
        assertThat(ChallengeTemplateContent.visibleTestDirectories(EDITOR_ROOT, JavaProjectLayout.INSTANCE,
                FrontendKind.ANGULAR)).containsExactly("src/test/java/ar/edu/utn/visible", "frontend/visible");
        assertThat(ChallengeTemplateContent.visibleTestDirectories(EDITOR_ROOT, CSharpProjectLayout.INSTANCE,
                FrontendKind.TYPESCRIPT)).containsExactly("visible", "frontend/visible");
    }

    @Test
    void aSavedStaticChallengeKeepsItsFrontendLayout() {
        assertThat(ChallengeTemplateContent.visibleTestDirectories(EDITOR_ROOT, JavaProjectLayout.INSTANCE,
                FrontendKind.STATIC)).containsExactly("src/test/java/ar/edu/utn/visible", "frontend/visible");
    }

    @Test
    void theRejectionNamesTheCsharpVisibleDirectoryInsteadOfTheTestsFolder() {
        List<String> directories = ChallengeTemplateContent.visibleTestDirectories(EDITOR_ROOT,
                CSharpProjectLayout.INSTANCE, FrontendKind.NONE);

        MisplacedTestSourceException rejection = new MisplacedTestSourceException(
                List.of("tests/visible/StudentServiceTests.cs"), directories);

        assertThat(rejection).hasMessageContaining("visible")
                .hasMessageContaining("tests/visible/StudentServiceTests.cs")
                .hasMessageNotContaining("tests folder");
    }

    @Test
    void theRejectionKeepsNamingTheJavaVisibleDirectory() {
        List<String> directories = ChallengeTemplateContent.visibleTestDirectories(EDITOR_ROOT,
                JavaProjectLayout.INSTANCE, FrontendKind.NONE);

        MisplacedTestSourceException rejection = new MisplacedTestSourceException(
                List.of("src/main/java/ar/edu/utn/MainTest.java"), directories);

        assertThat(rejection).hasMessageContaining("src/test/java/ar/edu/utn/visible")
                .hasMessageNotContaining("tests folder");
    }

    @Test
    void aTestUnderTheCsharpTestsVisibleFolderIsStillRefused() {
        List<String> misplaced = ChallengeTemplateContent.misplacedTestSources(EDITOR_ROOT,
                List.of(new WorkspaceFile("tests/visible/StudentServiceTests.cs", "class StudentServiceTests {}")),
                CSharpProjectLayout.INSTANCE);

        assertThat(misplaced).containsExactly("tests/visible/StudentServiceTests.cs");
    }

    @Test
    void aBugFixingTemplateWithoutAVisibleTestIsIncomplete() {
        List<String> missing = ChallengeTemplateContent.missing(EDITOR_ROOT, completeContent(), completeContent(),
                ChallengeType.BUG_FIXING, JavaProjectLayout.INSTANCE);

        assertThat(missing).containsExactly("src/test/java/ar/edu/utn/visible/");
    }

    @Test
    void aBugFixingTemplateWithAVisibleTestIsComplete() {
        List<WorkspaceFile> files = completeContent();
        files.add(new WorkspaceFile("src/test/java/ar/edu/utn/visible/FixTest.java", "class FixTest {}"));

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files, files, ChallengeType.BUG_FIXING,
                JavaProjectLayout.INSTANCE)).isEmpty();
    }

    private static List<WorkspaceFile> withTypeScriptFrontend(List<WorkspaceFile> files) {
        List<WorkspaceFile> composed = new java.util.ArrayList<>(files);
        for (String path : List.of("package.json", "README.md", "src/main.ts", "package-lock.json", "index.html",
                "vite.config.ts", "tsconfig.json", "vitest.config.ts", "visible/dom.test.ts")) {
            composed.add(new WorkspaceFile("frontend/" + path, "content"));
        }
        return composed;
    }

    @Test
    void aBugFixingTemplateWithAFrontendStillNeedsAVisibleBackendTest() {
        List<WorkspaceFile> files = withTypeScriptFrontend(completeContent());

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files, files, ChallengeType.BUG_FIXING,
                JavaProjectLayout.INSTANCE, FrontendKind.TYPESCRIPT))
                .as("a frontend test does not stand in for the backend one")
                .containsExactly("src/test/java/ar/edu/utn/visible/");
    }

    @Test
    void aBugFixingTemplateWithAFrontendAndAVisibleBackendTestIsComplete() {
        List<WorkspaceFile> files = withTypeScriptFrontend(completeContent());
        files.add(new WorkspaceFile("src/test/java/ar/edu/utn/visible/FixTest.java", "class FixTest {}"));

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files, files, ChallengeType.BUG_FIXING,
                JavaProjectLayout.INSTANCE, FrontendKind.TYPESCRIPT)).isEmpty();
    }

    @Test
    void aBugFixingTemplateWithAFrontendStillNeedsTheFrontendPieces() {
        List<WorkspaceFile> files = completeContent();
        files.add(new WorkspaceFile("src/test/java/ar/edu/utn/visible/FixTest.java", "class FixTest {}"));

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files, files, ChallengeType.BUG_FIXING,
                JavaProjectLayout.INSTANCE, FrontendKind.TYPESCRIPT)).contains("frontend/src/main.ts");
    }

    @Test
    void aBugFixingTemplateWhoseHiddenTestsLiveUnderEachGradedComponentIsComplete() {
        List<WorkspaceFile> main = withTypeScriptFrontend(without(completeContent(), "tests/grading.yml"));
        main.removeIf(file -> file.path().startsWith("tests/"));
        main.add(new WorkspaceFile("src/test/java/ar/edu/utn/visible/FixTest.java", "class FixTest {}"));
        List<WorkspaceFile> hidden = List.of(
                new WorkspaceFile("tests/grading.yml", "suites: []"),
                new WorkspaceFile("tests/composition-evaluation.json", """
                        {"composition_version": 2, "selected_components": ["api", "web"], "components": [
                          {"component_id": "api", "source_root": ".", "hidden_tests": []},
                          {"component_id": "web", "source_root": "frontend", "hidden_tests": []}]}
                        """),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/BugTest.java", "class BugTest {}"),
                new WorkspaceFile("tests/components/web/tests/hidden/bug-fix.test.ts", "it('ok', () => {});"));

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, main, hidden, ChallengeType.BUG_FIXING,
                JavaProjectLayout.INSTANCE, FrontendKind.TYPESCRIPT)).isEmpty();
    }

    @Test
    void otherWorkspaceTypesWithAFrontendStillAcceptAMissingVisibleTest() {
        List<WorkspaceFile> files = withTypeScriptFrontend(completeContent());

        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, files, files,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, JavaProjectLayout.INSTANCE, FrontendKind.TYPESCRIPT))
                .isEmpty();
    }

    @Test
    void otherWorkspaceTypesStillAcceptAMissingVisibleTest() {
        assertThat(ChallengeTemplateContent.missing(EDITOR_ROOT, completeContent(), completeContent(),
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, JavaProjectLayout.INSTANCE)).isEmpty();
    }
}