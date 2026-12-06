package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

/**
 * Where an attempt of a batch stands for the professor who watches it, derived on every read from its status, its
 * run and its reinference. It is the same classification the summary counts, so a row and the counts above it
 * never disagree.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetestItemStage {
    /** Not handed to a runner yet ({@code QUEUED} or {@code CLAIMED}). */
    WAITING,
    /** Handed to a runner, or scored again by the AI evaluator, without a result yet. */
    RUNNING,
    /** Its AI criteria must be scored again and wait for the professor to authorize the spend. */
    AWAITING_AI,
    /** It has a proposed grade that the confirmation can apply. */
    READY,
    /** It had no grade and got its first one from the ordinary pipeline. */
    FIRST_GRADED,
    /** It could not be run, or its run ended without a grade. */
    FAILED,
    /** It was not run, with the reason on the item. */
    SKIPPED,
    /** The confirmation already decided it: applied, unchanged, excluded, superseded or in conflict. */
    SETTLED
}
