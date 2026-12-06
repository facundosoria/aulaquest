package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.refactoring.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringAnalyzer;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class LocalRefactoringStackRunnerTest {

    @Test
    void localPreviewRefusesAWebStack() {
        var runner = new LocalRefactoringPreviewRunner(mock(RunnerClient.class),
                mock(InstructorTestFilesProvider.class), mock(RefactoringAnalyzer.class),
                mock(ToolchainRegistry.class));
        var run = RefactoringPreviewRun.builder().previewId("preview-1").challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).challengeStackId("spring-boot").componentsLayout(true)
                .templateCommitSha("template-sha").testsCommitSha("tests-sha")
                .testSource(PreviewTestSource.SAVED)
                .files(List.of(new WorkspaceFile("components/api/pom.xml", "<project/>"))).build();

        var result = runner.start(run);

        assertThat(result.outcome()).isNotNull();
        assertThat(result.outcome().reason()).isEqualTo(LocalRefactoringPreviewRunner.STACK_UNSUPPORTED);
    }

    @Test
    void localBaselineRefusesAWebStack() {
        var runner = new LocalRefactoringBaselineRunner(mock(RunnerClient.class), mock(WorkspaceService.class),
                mock(InstructorTestFilesProvider.class), mock(RefactoringAnalyzer.class),
                mock(ToolchainRegistry.class));
        var run = BaselineRun.builder().baselineId("baseline-1").challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).challengeStackId("spring-boot").componentsLayout(true)
                .templateCommitSha("template-sha").testsCommitSha("tests-sha").build();

        var result = runner.start(run);

        assertThat(result.outcome()).isNotNull();
        assertThat(result.outcome().reason()).isEqualTo(LocalRefactoringBaselineRunner.STACK_UNSUPPORTED);
    }
}
