package ar.edu.utn.frc.tup.p4.engine.runner;

/**
 * Why a test case did not pass. It decides how the feedback talks about
 * it: a wrong answer is only named, a crash or a timeout can also point at
 * the student's own line.
 */
public enum CaseFailureKind {

    /**
     * The solution ran to the end but its answer was not the expected one.
     */
    WRONG_OUTPUT,

    /**
     * The solution threw an exception.
     */
    EXCEPTION,

    /**
     * The solution did not finish within the time budget.
     */
    TIMEOUT
}
