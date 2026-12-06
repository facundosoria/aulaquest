package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LocalNodeRunnerClientTest {
    private final NodeProcessExecutor executor = mock(NodeProcessExecutor.class);
    private final LocalNodeWorkspace workspace = mock(LocalNodeWorkspace.class);
    private final List<FileContent> tests = List.of(FileContent.builder().path("visible/index.test.js").content("test").build());
    private final List<SourceFile> files = List.of(SourceFile.builder().path("src/index.js").content("solution").build());
    private LocalNodeRunnerClient runner;

    @BeforeEach
    void setup() throws Exception {
        when(workspace.root()).thenReturn(Path.of("project"));
        when(workspace.exists(DiskNodeWorkspace.REPORT_FILENAME)).thenReturn(true);
        when(workspace.report()).thenReturn(VitestJunitReportMapperTest.fixture("success"));
        when(executor.execute(anyList(), any(), anyMap(), any())).thenReturn(new NodeProcessExecutor.Outcome(0, ""));
        runner = new LocalNodeRunnerClient(executor, () -> workspace, Map.of("Path", "tools", "HOME", "home",
                "GIT_GITHUB_TOKEN", "secret", "SPRING_DATASOURCE_PASSWORD", "password", "NODE_OPTIONS", "--require evil",
                "NPM_TOKEN", "token", "NPM_CONFIG_REGISTRY", "private"), 180);
    }

    @Test
    void writesBothTreesUsesCiAndPassesOnlyAnAllowlistedEnvironment() {
        when(workspace.exists("package-lock.json")).thenReturn(true);
        assertThat(runner.run(files, tests, "ignored").passedCount()).isEqualTo(1);
        verify(workspace).write("src/index.js", "solution");
        verify(workspace).write("visible/index.test.js", "test");
        ArgumentCaptor<Map<String, String>> environment = ArgumentCaptor.forClass(Map.class);
        verify(executor).execute(eq(List.of("npm", "ci", "--no-audit", "--no-fund")), eq(Path.of("project")),
                environment.capture(), argThat(budget -> budget.compareTo(Duration.ofSeconds(180)) <= 0));
        assertThat(environment.getValue()).containsEntry("PATH", "tools").containsEntry("HOME", "home")
                .containsEntry("CI", "true").doesNotContainKeys("GIT_GITHUB_TOKEN", "SPRING_DATASOURCE_PASSWORD",
                        "NODE_OPTIONS", "NPM_TOKEN", "NPM_CONFIG_REGISTRY");
        assertThat(environment.getValue().keySet()).containsExactlyInAnyOrder("PATH", "HOME", "CI",
                "NPM_CONFIG_USERCONFIG", "NPM_CONFIG_GLOBALCONFIG", "NPM_CONFIG_CACHE");
        verify(executor).execute(eq(List.of("npx", "--no-install", "vitest", "run", "--reporter=junit",
                "--outputFile=" + DiskNodeWorkspace.REPORT_FILENAME)), any(), anyMap(), any());
        verify(workspace).close();
    }

    @Test
    void fallsBackToInstallOnlyWithoutALockfile() {
        runner.run(files, tests, "ignored");
        verify(executor).execute(eq(List.of("npm", "install", "--no-audit", "--no-fund")), any(), anyMap(), any());
    }

    @Test
    void dependencyFailureIsACompilationErrorWithNoSecretOutput() {
        when(executor.execute(argThat(command -> "npm".equals(command.getFirst())), any(), anyMap(), any()))
                .thenReturn(new NodeProcessExecutor.Outcome(1, "secret dependencies"));
        RunnerResult result = runner.run(files, tests, "ignored");
        assertThat(result.hasCompilationError()).isTrue();
        assertThat(result.getCases()).isEmpty();
        assertThat(result.getCompilationError()).doesNotContain("secret");
        verify(executor, never()).execute(argThat(command -> "npx".equals(command.getFirst())), any(), anyMap(), any());
        verify(workspace).close();
    }

    @Test
    void timeoutAndMissingExecutablePropagateAsOutagesAndAlwaysCleanUp() {
        when(executor.execute(anyList(), any(), anyMap(), any())).thenThrow(new IllegalStateException("timeout"));
        assertThatThrownBy(() -> runner.run(files, tests, "ignored")).hasMessage("timeout");
        verify(workspace).close();
    }

    @Test
    void missingExecutableIsNotAnIncorrectStudentSolution() {
        when(executor.execute(anyList(), any(), anyMap(), any()))
                .thenThrow(new java.io.UncheckedIOException(new java.io.IOException("missing npm")));
        assertThatThrownBy(() -> runner.run(files, tests, "ignored")).isInstanceOf(java.io.UncheckedIOException.class);
        verify(workspace).close();
    }

    @Test
    void aSuiteThatCannotLoadIsACompilationError() throws Exception {
        when(workspace.report()).thenReturn(VitestJunitReportMapperTest.fixture("load"));
        assertThat(runner.run(files, tests, "ignored").hasCompilationError()).isTrue();
        verify(workspace).close();
    }

    @Test
    void missingReportAndEmptyFailedRunCannotBeGraded() {
        when(workspace.exists(DiskNodeWorkspace.REPORT_FILENAME)).thenReturn(false);
        assertThat(runner.run(files, tests, "ignored").hasCompilationError()).isTrue();
    }

    @Test
    void missingNodeRuntimeAndInvalidBudgetsAreExplicit() {
        when(executor.execute(anyList(), any(), anyMap(), any())).thenReturn(new NodeProcessExecutor.Outcome(1, ""));
        assertThatThrownBy(() -> runner.run(files, tests, "ignored")).hasMessageContaining("runtime unavailable");
        assertThatThrownBy(() -> new LocalNodeRunnerClient(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LocalNodeRunnerClient(3601)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void inputsCannotPreseedTheInternalReportOrNpmConfiguration() {
        for (String path : List.of(".runner-report.xml", "src/../.runner-user.npmrc")) {
            assertThatThrownBy(() -> runner.run(List.of(SourceFile.builder().path(path).content("forged").build()),
                    tests, "ignored")).hasMessageContaining("Reserved");
        }
        verify(workspace, times(2)).close();
        verifyNoInteractions(executor);
    }

    @Test
    void aFailedVitestExitCannotAcceptAnAllPassedReport() {
        when(executor.execute(argThat(command -> "npx".equals(command.getFirst())), any(), anyMap(), any()))
                .thenReturn(new NodeProcessExecutor.Outcome(1, "load error"));
        assertThat(runner.run(files, tests, "ignored").hasCompilationError()).isTrue();
    }
}
