package com.utn.socialnotifications.bienestar.model;

/**
 * Lifecycle of one AI score for an attempt.
 *
 * <p>Only {@link #EMITTED} and {@link #MODIFIED} scores count for the wellbeing average: a
 * {@link #PENDING} score is an evaluation the AI service still owes, and a
 * {@link #NOT_EVALUATED} score means the evaluation finished without a usable result. The design is
 * explicit that pending, unavailable or unusable tutor evaluations neither reward nor punish the
 * student.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum AiScoreStatus {

    /** The tutor evaluation was issued. */
    EMITTED,

    /** The evaluation could not run yet; the score is unknown. */
    PENDING,

    /** An already issued score was corrected (appeal or audit). */
    MODIFIED,

    /** The evaluation finished without a score (no usable chat or retries exhausted). */
    NOT_EVALUATED
}
