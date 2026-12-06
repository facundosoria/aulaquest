package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.refactoring.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringAnalyzer;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LocalRefactoringRunnersTest {

    private static final String TEMPLATE = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final RefactoringMetrics METRICS = new RefactoringMetrics(BigDecimal.valueOf(50),
            BigDecimal.valueOf(70), 5, 2, 1, 1);

    private static final ToolchainRegistry TOOLCHAINS = new ToolchainRegistry(
            List.of(new JavaToolchainModule()), ToolchainProperties.allEnabled());

    @Mock
    private RunnerClient runnerClient;
    @Mock
    private InstructorTestFilesProvider testFiles;
    @Mock
    private RefactoringAnalyzer analyzer;
    @Mock
    private WorkspaceService workspace;

    @Test
    void theLocalBaselineRunnerTurnsAPassingStarterIntoReady() {
        LocalRefactoringBaselineRunner runner = new LocalRefactoringBaselineRunner(runnerClient, workspace,
                testFiles, analyzer, TOOLCHAINS);
        when(testFiles.fetchPinnedTestFiles(any(), any(), any(), any(), any())).thenReturn(List.of(testFile()));
        when(workspace.readInlineTemplate("challenge-1", TEMPLATE, TESTS)).thenReturn(snapshot());
        when(analyzer.metrics(any(), any(), any(), any())).thenReturn(Optional.of(METRICS));
        when(runnerClient.run(any(), any(), any(), any())).thenReturn(RunnerResult.of(null,
                List.of(CaseResult.builder().caseId("T#a").passed(true).build())));

        var handoff = runner.start(BaselineRun.builder().baselineId("baseline-1").challengeId("challenge-1")
                .templateCommitSha(TEMPLATE).testsCommitSha(TESTS).language(ProgrammingLanguage.JAVA)
                .styleChecks(Set.of(StyleCheck.NAMING)).build());

        assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.READY);
        assertThat(handoff.outcome().metrics()).isEqualTo(METRICS);
        verify(analyzer).metrics(eq(ProgrammingLanguage.JAVA), eq(JavaProjectLayout.INSTANCE),
                eq(Set.of(StyleCheck.NAMING)), any());
    }

    @Test
    void theLocalBaselineRunnerDoesNotInventMetricsWhenAnalysisFails() {
        LocalRefactoringBaselineRunner runner = new LocalRefactoringBaselineRunner(runnerClient, workspace,
                testFiles, analyzer, TOOLCHAINS);
        when(testFiles.fetchPinnedTestFiles(any(), any(), any(), any(), any())).thenReturn(List.of(testFile()));
        when(workspace.readInlineTemplate("challenge-1", TEMPLATE, TESTS)).thenReturn(snapshot());
        when(analyzer.metrics(any(), any(), any(), any())).thenReturn(Optional.empty());
        when(runnerClient.run(any(), any(), any(), any())).thenReturn(RunnerResult.of(null,
                List.of(CaseResult.builder().caseId("T#a").passed(true).build())));

        var handoff = runner.start(BaselineRun.builder().baselineId("baseline-1").challengeId("challenge-1")
                .templateCommitSha(TEMPLATE).testsCommitSha(TESTS).language(ProgrammingLanguage.JAVA).build());

        assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(handoff.outcome().reason()).isEqualTo("The refactoring analyzer could not compute the starter metrics");
        assertThat(handoff.outcome().metrics()).isNull();
    }

    @Test
    void theLocalPreviewRunnerRefusesCompleteDraftsInsteadOfClaimingReady() {
        LocalRefactoringPreviewRunner runner = new LocalRefactoringPreviewRunner(runnerClient, testFiles, analyzer,
                TOOLCHAINS);
        RefactoringPreviewRun preview = RefactoringPreviewRun.builder().previewId("preview-1")
                .challengeId("challenge-1").language(ProgrammingLanguage.JAVA).testsCommitSha(TESTS)
                .testSource(ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT)
                .files(List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"))).build();

        var handoff = runner.start(preview);

        assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(handoff.outcome().reason()).isEqualTo(LocalRefactoringPreviewRunner.DRAFT_UNSUPPORTED);
        org.mockito.Mockito.verifyNoInteractions(runnerClient, testFiles);
    }

    @Test
    void theLocalPreviewRunnerTurnsAPassingDraftIntoReady() {
        LocalRefactoringPreviewRunner runner = new LocalRefactoringPreviewRunner(runnerClient, testFiles, analyzer,
                TOOLCHAINS);
        when(testFiles.fetchPinnedTestFiles(any(), any(), any(), any(), any())).thenReturn(List.of(testFile()));
        when(analyzer.metrics(any(), any(), any(), any())).thenReturn(Optional.of(METRICS));
        when(runnerClient.run(any(), any(), any(), any())).thenReturn(RunnerResult.of(null,
                List.of(CaseResult.builder().caseId("T#a").passed(true).build())));
        RefactoringPreviewRun preview = RefactoringPreviewRun.builder().previewId("preview-1")
                .challengeId("challenge-1").language(ProgrammingLanguage.JAVA).testsCommitSha(TESTS)
                .styleChecks(Set.of(StyleCheck.LONG_METHOD))
                .files(List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"))).build();

        var handoff = runner.start(preview);

        assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.READY);
        verify(analyzer).metrics(eq(ProgrammingLanguage.JAVA), eq(JavaProjectLayout.INSTANCE),
                eq(Set.of(StyleCheck.LONG_METHOD)), any());
    }

    private static FileContent testFile() {
        return FileContent.builder().path("src/test/java/ar/edu/utn/hidden/T.java").content("class T {}").build();
    }

    private static InlineTemplateSnapshot snapshot() {
        return new InlineTemplateSnapshot(TEMPLATE,
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")),
                List.of(new WorkspaceFile("src/test/java/ar/edu/utn/hidden/T.java", "class T {}")));
    }
}
