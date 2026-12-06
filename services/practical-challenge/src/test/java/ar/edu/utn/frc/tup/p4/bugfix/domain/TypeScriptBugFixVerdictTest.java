package ar.edu.utn.frc.tup.p4.bugfix.domain;

import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.VitestJunitReportMapper;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The verdict of a TypeScript bug-fixing draft, over two reports that Vitest 3.2.7 really wrote for the base template:
 * the starter, with the one-character bug, and the same project with the bug fixed. The files are in
 * {@code src/test/resources/engine/vitest}.
 */
class TypeScriptBugFixVerdictTest {

    private static final DraftLayout TS = DraftLayout.of(TypeScriptProjectLayout.INSTANCE);

    private static final List<WorkspaceFile> DRAFT = List.of(
            new WorkspaceFile("src/index.ts", "export const a = 1;"),
            new WorkspaceFile("visible/index.test.ts", "it('a', () => {});"),
            new WorkspaceFile("tests/hidden/index.test.ts", "it('b', () => {});"),
            new WorkspaceFile("tests/grading.yml", "profile: node22-vitest"));

    private static final List<FileContent> SUITES = List.of(
            FileContent.builder().path("visible/index.test.ts").build(),
            FileContent.builder().path("hidden/index.test.ts").build());

    private static byte[] report(String name) throws Exception {
        try (var stream = TypeScriptBugFixVerdictTest.class.getResourceAsStream("/engine/vitest/" + name + ".xml")) {
            return stream.readAllBytes();
        }
    }

    private static BaselineOutcome outcome(String name) throws Exception {
        RunnerResult result = new VitestJunitReportMapper().parse(report(name), SUITES);
        return BaselineOutcome.of(result);
    }

    @Test
    void theStarterWithTheBugHasAFailingPrivateTestSoTheBugIsReal() throws Exception {
        BaselineOutcome starter = outcome("typescript-bug-starter");
        List<String> privateSuites = DraftSnapshot.of(TS, DRAFT).privateClasses();

        BaselineOutcome verdict = DraftPreviewVerdict.apply(starter, privateSuites);

        assertThat(privateSuites).containsExactly("hidden/index.test.ts");
        assertThat(starter.failingTests()).hasSize(3);
        assertThat(verdict.status()).isEqualTo(BaselineStatus.READY);
    }

    @Test
    void tellsAVisibleFailureFromAPrivateOneByTheSuiteOfTheCase() throws Exception {
        BaselineOutcome starter = outcome("typescript-bug-starter");
        List<String> privateSuites = DraftSnapshot.of(TS, DRAFT).privateClasses();

        List<String> privateCases = starter.failingTests().stream()
                .filter(test -> DraftSnapshot.isPrivateCase(test, privateSuites)).toList();
        List<String> visibleCases = starter.failingTests().stream()
                .filter(test -> !DraftSnapshot.isPrivateCase(test, privateSuites)).toList();

        assertThat(privateCases).hasSize(2).allMatch(test -> test.startsWith("hidden/index.test.ts#"));
        assertThat(visibleCases).hasSize(1).allMatch(test -> test.startsWith("visible/index.test.ts#"));
    }

    @Test
    void theFixedProjectHasNoFailingTestSoThereIsNoBugToFix() throws Exception {
        BaselineOutcome fixed = outcome("typescript-bug-fixed");
        List<String> privateSuites = DraftSnapshot.of(TS, DRAFT).privateClasses();

        BaselineOutcome verdict = DraftPreviewVerdict.apply(fixed, privateSuites);

        assertThat(fixed.failingTests()).isEmpty();
        assertThat(verdict.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(verdict.reason()).isEqualTo(BaselineOutcome.NO_FAILING_TEST);
    }

    @Test
    void aDraftWithoutPrivateTestsCannotBeJudged() throws Exception {
        BaselineOutcome starter = outcome("typescript-bug-starter");

        BaselineOutcome verdict = DraftPreviewVerdict.apply(starter, List.of());

        assertThat(verdict.status()).isEqualTo(BaselineStatus.FAILED);
    }
}
