package ar.edu.utn.frc.tup.p4.assessment.regrade.domain;

/**
 * Lifecycle of one teacher re-correction. A row starts as {@link #PENDING} and ends in one of the
 * other three; the values are stored as written, so they are part of the contract.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RegradeStatus {

    /** Accepted and still running (only the remote runner of phase 2 leaves a row here). */
    PENDING,

    /** Finished with a compiled, graded run. */
    COMPLETED,

    /** Finished, but the suggested copy does not compile. */
    NO_COMPILE,

    /** Finished without a usable result: runner failure, lost result or missing inputs. */
    ERROR
}
