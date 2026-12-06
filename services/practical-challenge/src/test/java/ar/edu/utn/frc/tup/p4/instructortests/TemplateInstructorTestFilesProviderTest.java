package ar.edu.utn.frc.tup.p4.instructortests;

import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TemplateInstructorTestFilesProviderTest {

    private final WorkspaceService workspaceService = mock(WorkspaceService.class);

    private final TemplateInstructorTestFilesProvider provider =
            new TemplateInstructorTestFilesProvider(workspaceService);

    @Test
    void handsOverTheAuthoredJunitSourcesUnderTheSandboxTestRoot() {
        when(workspaceService.getTemplateTestFiles("challenge-1")).thenReturn(List.of(
                new WorkspaceFile("template/tests/public/SumaTest.java", "class SumaTest {}")));

        List<FileContent> files = provider.fetchTestFiles("challenge-1");

        assertEquals(List.of(FileContent.builder()
                .path("src/test/java/public/SumaTest.java")
                .content("class SumaTest {}")
                .build()), files);
    }

    @Test
    void leavesOutFilesThatAreNotJavaSources() {
        when(workspaceService.getTemplateTestFiles("challenge-1")).thenReturn(List.of(
                new WorkspaceFile("template/tests/public/cases.json", "{}")));

        assertEquals(List.of(), provider.fetchTestFiles("challenge-1"));
    }

    @Test
    void mapsLegacyPublicTestFilesToThePublicMavenPackage() {
        when(workspaceService.getTemplateTestFiles("challenge-1")).thenReturn(List.of(
                new WorkspaceFile("template/tests/public/SumaTest.java", "class SumaTest {}")));

        assertEquals("tests/src/test/java/ar/edu/utn/visible/SumaTest.java",
                provider.fetchSandboxTestFiles("challenge-1").getFirst().getPath());
    }

    @Test
    void keepsTheHiddenPackagePathWhenPreparingPrivateEvaluationSources() {
        when(workspaceService.getTemplateTestFiles("challenge-1")).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "# fixture only; no Sandbox settings asserted"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        List<FileContent> files = provider.fetchSandboxTestFiles("challenge-1");

        assertEquals(List.of(FileContent.builder()
                .path("tests/grading.yml")
                .content("# fixture only; no Sandbox settings asserted")
                .build(), FileContent.builder()
                .path("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java")
                .content("class HiddenTest {}")
                .build()), files);
    }

    @Test
    void localEvaluationReceivesOnlyJavaTestSourcesFromTheWrapper() {
        when(workspaceService.getTemplateTestFiles("challenge-1")).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "# fixture only; no Sandbox settings asserted"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        List<FileContent> files = provider.fetchTestFiles("challenge-1");

        assertEquals(List.of(FileContent.builder()
                .path("src/test/java/ar/edu/utn/hidden/HiddenTest.java")
                .content("class HiddenTest {}")
                .build()), files);
    }

    @Test
    void theRefactoringPolicyNeverReachesTheRunner() {
        when(workspaceService.getTemplateTestFiles("challenge-1")).thenReturn(List.of(
                new WorkspaceFile("tests/refactoring.yml", "schema_version: 1"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        assertEquals(List.of("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java"),
                provider.fetchSandboxTestFiles("challenge-1").stream().map(FileContent::getPath).toList());
    }

    @Test
    void anEmptyTestsTreeGivesNoFiles() {
        when(workspaceService.getTemplateTestFiles("challenge-1")).thenReturn(List.of());

        assertEquals(List.of(), provider.fetchTestFiles("challenge-1"));
    }

    @Test
    void nodeReceivesVisibleHiddenAndAuxiliaryFilesAtTheirOriginalRunnablePaths() {
        when(workspaceService.getLocalTemplateTestFiles("js", ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT)).thenReturn(List.of(
                new WorkspaceFile("template/visible/index.test.js", "visible"),
                new WorkspaceFile("tests/hidden/index.spec.js", "hidden"),
                new WorkspaceFile("tests/hidden/fixture.json", "{}"),
                new WorkspaceFile("tests/grading.yml", "ignored")));
        var files = provider.fetchLocalTestFiles("js", ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT);
        assertEquals(List.of("visible/index.test.js", "tests/hidden/index.spec.js", "tests/hidden/fixture.json"),
                files.stream().map(FileContent::getPath).toList());
        assertEquals(List.of(), provider.fetchTestFiles("js"));
    }

    @Test
    void pinnedTypeScriptTestsUseTheTypeScriptLayout() {
        String template = "a".repeat(40);
        String tests = "b".repeat(40);
        when(workspaceService.readInlineTemplate("challenge-ts", template, tests))
                .thenReturn(new InlineTemplateSnapshot(template, tests, List.of(),
                        List.of(new WorkspaceFile("tests/hidden/index.test.ts", "test")), null));

        List<FileContent> files = provider.fetchPinnedTestFiles("challenge-ts", template, tests,
                ProgrammingLanguage.TYPESCRIPT, TypeScriptProjectLayout.INSTANCE);

        assertEquals(List.of(FileContent.builder().path("tests/hidden/index.test.ts").content("test").build()),
                files);
    }

    @Test
    void pinnedCSharpTestsUseTheCSharpLayout() {
        String template = "a".repeat(40);
        String tests = "b".repeat(40);
        when(workspaceService.readInlineTemplate("challenge-cs", template, tests))
                .thenReturn(new InlineTemplateSnapshot(template, tests, List.of(),
                        List.of(new WorkspaceFile("tests/hidden/AdditionTests.cs", "test")), null));

        List<FileContent> files = provider.fetchPinnedTestFiles("challenge-cs", template, tests,
                ProgrammingLanguage.CSHARP, CSharpProjectLayout.INSTANCE);

        assertEquals(List.of(FileContent.builder().path("tests/hidden/AdditionTests.cs").content("test").build()),
                files);
    }

    @Test
    void explicitJavaRetainsLegacyPathsEvenInADirectoryNamedHidden() {
        when(workspaceService.getTemplateTestFiles("java")).thenReturn(List.of(
                new WorkspaceFile("tests/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("tests/hidden/fixture.json", "{}")));
        assertEquals(provider.fetchTestFiles("java"), provider.fetchLocalTestFiles("java",
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA));
        assertEquals("hidden/HiddenTest.java", provider.fetchTestFiles("java").getFirst().getPath());
    }
}
