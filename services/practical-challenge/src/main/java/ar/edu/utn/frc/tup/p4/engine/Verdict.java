package ar.edu.utn.frc.tup.p4.engine;

/**
 * Suggested pass/fail reading of an evaluation. It is only a suggestion:
 * the human corrector (Motor, in the domain the platform models) makes
 * the real decision.
 */
public enum Verdict {

    /**
     * Correctness reached the profile's threshold: the suggestion is to
     * approve the attempt.
     */
    PASSED,

    /**
     * Correctness did not reach the profile's threshold: the suggestion
     * is not to approve the attempt.
     */
    NOT_PASSED
}
