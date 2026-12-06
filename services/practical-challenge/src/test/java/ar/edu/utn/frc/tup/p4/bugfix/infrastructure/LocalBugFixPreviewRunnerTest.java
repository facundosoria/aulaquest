package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LocalBugFixPreviewRunnerTest {

    @Test
    void runsDraftJavaFilesWithSavedHiddenTests() {
        RunnerClient runner = mock(RunnerClient.class);
        InstructorTestFilesProvider tests = mock(InstructorTestFilesProvider.class);
        when(tests.fetchPinnedTestFiles("challenge-1", null, "saved-tests-sha"))
                .thenReturn(List.of(FileContent.builder().path("MaxTest.java").content("class MaxTest {}").build()));
        when(runner.run(any(), any(), eq(null), eq(ProgrammingLanguage.JAVA))).thenReturn(RunnerResult.of(null,
                List.of(CaseResult.builder().caseId("MaxTest#largerFirst").passed(true).build())));
        var run = BugFixPreviewRun.builder().previewId("preview-1").challengeId("challenge-1")
                .testsCommitSha("saved-tests-sha").language(ProgrammingLanguage.JAVA).files(List.of(new WorkspaceFile("Main.java", "class Main {}")))
                .build();

        var result = new LocalBugFixPreviewRunner(runner, tests).start(run);

        assertThat(result.outcome().status().name()).isEqualTo("INVALID");
        assertThat(result.outcome().passingTests()).containsExactly("MaxTest#largerFirst");
        verify(runner).run(any(), any(), eq(null), eq(ProgrammingLanguage.JAVA));
    }

    @Test
    void simulatesDraftsWithoutCallingSandboxOrTheLocalCompiler() {
        RunnerClient runner = mock(RunnerClient.class);
        InstructorTestFilesProvider tests = mock(InstructorTestFilesProvider.class);
        var run = BugFixPreviewRun.builder().previewId("preview-1").challengeId("challenge-1")
                .language(ProgrammingLanguage.JAVA).testSource(PreviewTestSource.DRAFT)
                .privateTestClasses(List.of("ar.edu.utn.hidden.HiddenTest"))
                .files(List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                        new WorkspaceFile("src/main/java/com/acme/tests/Util.java", "class Util {}"),
                        new WorkspaceFile("src/test/java/ar/edu/utn/visible/VisibleTest.java", "class VisibleTest {}"),
                        new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                                "class HiddenTest {}"),
                        new WorkspaceFile("tests/grading.yml", "version: 1")))
                .build();

        var result = new LocalBugFixPreviewRunner(runner, tests).start(run);

        assertThat(result.outcome().status()).isEqualTo(ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus.READY);
        assertThat(result.outcome().failingTests()).containsExactly("ar.edu.utn.hidden.HiddenTest#localSimulation");
        assertThat(result.outcome().reason()).contains("Local simulation");
        verifyNoInteractions(runner, tests);
    }
}
