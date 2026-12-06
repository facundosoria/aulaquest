package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BaselineHandoff;
import ar.edu.utn.frc.tup.p4.bugfix.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LocalBugFixBaselineRunnerTest {

    private static final BaselineRun RUN = BaselineRun.builder().baselineId("run-1").challengeId("challenge-1")
            .repositoryUrl("https://github.com/org/c").courseId("course-1").creatorId("professor-1")
            .language(ProgrammingLanguage.JAVA).templateCommitSha("a".repeat(40)).testsCommitSha("b".repeat(40))
            .build();

    private static final List<FileContent> TESTS = List.of(
            FileContent.builder().path("CalcTest.java").content("class CalcTest {}").build());

    @Mock
    private RunnerClient runnerClient;

    @Mock
    private WorkspaceService workspaceService;

    @Mock
    private InstructorTestFilesProvider testFilesProvider;

    private LocalBugFixBaselineRunner runner;

    @BeforeEach
    void setUp() {
        runner = new LocalBugFixBaselineRunner(runnerClient, workspaceService, testFilesProvider);
    }

    @Test
    void runsTheTestsAgainstTheCodeSourcesOfTheTemplate() {
        when(testFilesProvider.fetchPinnedTestFiles("challenge-1", RUN.getTemplateCommitSha(), RUN.getTestsCommitSha())).thenReturn(TESTS);
        when(workspaceService.readInlineTemplate("challenge-1", RUN.getTemplateCommitSha(), RUN.getTestsCommitSha())).thenReturn(new InlineTemplateSnapshot("a".repeat(40),
                List.of(new WorkspaceFile("src/main/java/Calc.java", "class Calc {}"),
                        new WorkspaceFile("statement.md", "# Statement"),
                        new WorkspaceFile("tests/PublicTest.java", "class PublicTest {}"),
                        new WorkspaceFile("src/test/java/OtherTest.java", "class OtherTest {}"),
                        new WorkspaceFile(null, "")),
                List.of()));
        when(runnerClient.run(anyList(), eq(TESTS), any(), eq(ProgrammingLanguage.JAVA))).thenReturn(RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("CalcTest#divides").passed(false).build())));

        BaselineHandoff handoff = runner.start(RUN);

        assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.READY);
        assertThat(handoff.outcome().failingTests()).containsExactly("CalcTest#divides");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SourceFile>> sources = ArgumentCaptor.forClass(List.class);
        verify(runnerClient).run(sources.capture(), eq(TESTS), any(), eq(ProgrammingLanguage.JAVA));
        assertThat(sources.getValue()).extracting(SourceFile::getPath).containsExactly("src/main/java/Calc.java");
    }

    @Test
    void failsWithoutHiddenTests() {
        when(testFilesProvider.fetchPinnedTestFiles("challenge-1", RUN.getTemplateCommitSha(), RUN.getTestsCommitSha())).thenReturn(List.of());

        BaselineHandoff handoff = runner.start(RUN);

        assertThat(handoff.outcome().reason()).isEqualTo(LocalBugFixBaselineRunner.NO_TESTS);
        verifyNoInteractions(runnerClient);
    }

    @Test
    void failsWhenTheRunCannotBeDone() {
        when(testFilesProvider.fetchPinnedTestFiles("challenge-1", RUN.getTemplateCommitSha(), RUN.getTestsCommitSha())).thenThrow(new IllegalStateException("no git"));

        BaselineHandoff handoff = runner.start(RUN);

        assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(handoff.outcome().reason()).isEqualTo(LocalBugFixBaselineRunner.NOT_RUN);
    }
}
