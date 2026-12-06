package ar.edu.utn.frc.tup.p4.bugfix.domain;

/**
 * State of the run of the hidden tests against the original, buggy code of a
 * bug-fixing challenge.
 */
public enum BaselineStatus {

    /**
     * The run was requested and its answer has not arrived yet.
     */
    PENDING,

    /**
     * The run ended and at least one test failed: those tests are the ones the
     * student has to make pass.
     */
    READY,

    /**
     * The run ended and every test passed: the tests do not detect the bug, so
     * the challenge cannot be graded.
     */
    INVALID,

    /**
     * The run could not be graded (the code or the tests do not compile, the
     * sandbox failed or cut the run short); it has to be requested again.
     */
    FAILED
}
