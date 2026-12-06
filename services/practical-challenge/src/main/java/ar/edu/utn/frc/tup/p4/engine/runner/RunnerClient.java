package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import java.util.List;

/**
 * Port to the external execution engine (sandbox). The engine core
 * orchestrates it: it hands over the solution and the tests, and gets
 * back a raw, per-case result. Phase 1 ships only
 * {@link StubRunnerClient}; a real HTTP adapter against the sandbox
 * image replaces it without the rest of the engine changing.
 */
public interface RunnerClient {

    /**
     * Runs the solution against the tests in the sandbox.
     * @param files the solution's source files
     * @param testFiles the instructor's JUnit test sources to run against the solution
     * @param sandboxImageId the sandbox image to run them in
     * @return the raw outcome of the run
     * @throws RuntimeException if the sandbox is down or times out
     */
    RunnerResult run(List<SourceFile> files, List<FileContent> testFiles, String sandboxImageId);
    /**
     * Language-aware entry point; legacy runners retain their exact implementation.
     * @param files solution files
     * @param testFiles instructor tests
     * @param sandboxImageId configured image hint
     * @param language challenge language
     * @return runner outcome
     */
    default RunnerResult run(List<SourceFile> files, List<FileContent> testFiles, String sandboxImageId,
            ProgrammingLanguage language) {
        return run(files, testFiles, sandboxImageId);
    }
}
