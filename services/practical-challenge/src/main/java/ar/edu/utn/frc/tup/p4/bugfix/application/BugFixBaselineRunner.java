package ar.edu.utn.frc.tup.p4.bugfix.application;

/**
 * Starts the run of the hidden tests of a challenge against its original code,
 * the way the configured sandbox mode runs a student's solution.
 */
public interface BugFixBaselineRunner {

    /**
     * Prefix of the attempt id the sandbox receives for one of these runs: it is
     * not an attempt, and the prefix keeps it apart from every attempt id.
     */
    String CORRELATION_PREFIX = "bug-fix-baseline:";

    /**
     * Starts one run. Called with no transaction open, since it reaches the
     * sandbox or runs the tests locally.
     * @param run what to run, already resolved
     * @return what the start gave back
     */
    BaselineHandoff start(BaselineRun run);
}
