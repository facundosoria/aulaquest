package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import lombok.NoArgsConstructor;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Local runner: compiles the solution together with the instructor's JUnit
 * suite and runs it with the JDK, for development and testing only. It does
 * not isolate or sandbox the code it runs, so it must never be reachable from
 * a student-facing flow; it is registered only outside the {@code prod} profile.
 */
@Component
@Profile("!prod")
@NoArgsConstructor
public class LocalRunnerClient implements RunnerClient {

    /**
     * {@inheritDoc}
     */
    @Override
    public RunnerResult run(List<SourceFile> files, List<FileContent> testFiles, String sandboxImageId) {
        Path junitJar = LocalRunnerSupport.junitConsoleJar();
        LocalRunnerSupport.Workspace workspace = LocalRunnerSupport.prepareWorkspace(files, testFiles);
        try {
            String compilationError = LocalRunnerSupport.compile(workspace, junitJar);
            if (compilationError != null) {
                return RunnerResult.of(compilationError, List.of());
            }
            return RunnerResult.of(null, LocalRunnerSupport.runSuite(workspace, junitJar));
        } finally {
            LocalRunnerSupport.deleteRecursively(workspace.getRoot());
        }
    }

    /**
     * Compiles the given files without running anything, for a cheap
     * "does this compile" check.
     * @param files the solution's source files
     * @return the compiler's diagnostics, or empty if it compiled
     */
    public Optional<String> compileOnly(List<SourceFile> files) {
        LocalRunnerSupport.Workspace workspace = LocalRunnerSupport.prepareWorkspace(files, List.of());
        try {
            return Optional.ofNullable(LocalRunnerSupport.compile(workspace, LocalRunnerSupport.junitConsoleJar()));
        } finally {
            LocalRunnerSupport.deleteRecursively(workspace.getRoot());
        }
    }
}
