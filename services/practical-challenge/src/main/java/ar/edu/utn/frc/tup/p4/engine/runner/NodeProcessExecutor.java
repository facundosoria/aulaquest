package ar.edu.utn.frc.tup.p4.engine.runner;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Process boundary, replaceable by a deterministic fake in runner tests. */
@FunctionalInterface
public interface NodeProcessExecutor {
    /**
     * Executes with bounded output and a whole process-tree timeout.
     * @param command executable and separate arguments
     * @param directory working directory
     * @param environment complete allowlisted environment
     * @param timeout remaining wall-clock budget
     * @return exit code and bounded output
     */
    Outcome execute(List<String> command, Path directory, Map<String, String> environment, Duration timeout);

    /**
     * Captured process outcome.
     * @param exitCode process status
     * @param output bounded combined output, never sent to a student
     */
    record Outcome(int exitCode, String output) { }
}
