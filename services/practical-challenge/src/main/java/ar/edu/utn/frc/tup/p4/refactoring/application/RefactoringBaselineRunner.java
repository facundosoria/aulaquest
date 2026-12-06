package ar.edu.utn.frc.tup.p4.refactoring.application;

/**
 * Starts the run of the hidden regression tests of a refactoring challenge
 * against its starter, the way the configured sandbox mode runs a student's
 * solution.
 */
public interface RefactoringBaselineRunner {

    /** Prefix of the attempt id the sandbox receives for one of these runs. */
    String CORRELATION_PREFIX = "refactoring-baseline:";

    /**
     * Starts one run. Called with no transaction open.
     * @param run what to run, already resolved
     * @return what the start gave back
     */
    BaselineHandoff start(BaselineRun run);
}
