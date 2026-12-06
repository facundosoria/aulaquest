package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

/**
 * Where one attempt of a retest batch is in its life. The values are stored as written, so they are
 * part of the contract.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetestItemStatus {

    /** Accepted and waiting for the worker. */
    QUEUED,

    /** Taken by a worker that is about to dispatch it. */
    CLAIMED,

    /** Handed to the runner; the result is the one of its re-correction row. */
    DISPATCHED,

    /** Not run, with the reason in {@link RetestReasonCode}. */
    SKIPPED,

    /** The run could not be started or ended without a usable grade. */
    FAILED,

    /** Confirmed, but the new grade equals the one the attempt already had. */
    UNCHANGED,

    /** Confirmed; the new grade was appended as a grade revision. */
    APPLIED,

    /** Confirmed, but the grade of the attempt changed after the batch was asked, so nothing was applied. */
    SUPERSEDED,

    /** Left out of the confirmation by the professor. */
    EXCLUDED,

    /** Confirmed, but the grade adjustment refused the change. */
    CONFLICT,

    /** The ordinary pipeline gave the attempt its first grade; there is nothing to confirm. */
    GRADED
}
