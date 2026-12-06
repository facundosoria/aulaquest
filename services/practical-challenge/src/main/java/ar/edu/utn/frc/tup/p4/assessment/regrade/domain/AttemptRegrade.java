package ar.edu.utn.frc.tup.p4.assessment.regrade.domain;

import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One teacher re-correction: the frozen submission with the suggestions of a published review
 * applied, run again to show the grade it would get. Nothing here is a correction of the attempt.
 *
 * @param regradeId the re-correction
 * @param attemptId the attempt it re-corrects
 * @param codeReviewId the published review whose suggestions were applied
 * @param baseCorrectionId the latest correction at request time, or null
 * @param submittedSha the frozen submission the copy starts from
 * @param appliedCommentIds the suggestions applied
 * @param snapshot the platform commit the copy ran from, or null in local mode
 * @param status the lifecycle state
 * @param quality the grade the copy would get, or null when there is none
 * @param verdict the verdict of the copy, or null
 * @param feedback the feedback items shown to the teacher
 * @param errorReason the reason of an ERROR, or null
 * @param requestedBy the teacher who asked
 * @param requestedAt when it was asked
 * @param completedAt when it finished, or null while pending
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptRegrade(UUID regradeId, String attemptId, UUID codeReviewId, UUID baseCorrectionId,
        String submittedSha, List<UUID> appliedCommentIds, RegradeSnapshot snapshot, RegradeStatus status,
        BigDecimal quality, Verdict verdict, List<FeedbackItem> feedback, String errorReason,
        String requestedBy, Instant requestedAt, Instant completedAt) {

    /** Reason of an ERROR whose pending row outlived the wait for its result. */
    public static final String RESULT_LOST = "RESULT_LOST";

    /** Reason of an ERROR when the runner gave no result for the copy. */
    public static final String RUNNER_FAILED = "RUNNER_FAILED";

    /** Reason of an ERROR when the sandbox could not be reached for the copy. */
    public static final String SANDBOX_UNAVAILABLE = "SANDBOX_UNAVAILABLE";

    /** Reason of an ERROR when the sandbox refused the copy. */
    public static final String SANDBOX_REJECTED = "SANDBOX_REJECTED";

    /** Reason of an ERROR when the platform snapshot of the copy could not be committed. */
    public static final String SNAPSHOT_FAILED = "SNAPSHOT_FAILED";

    /** Reason of an ERROR when the sandbox answer of a finished copy is malformed. */
    public static final String SANDBOX_RESULT_INVALID = "SANDBOX_RESULT_INVALID";

    /** Reason of an ERROR when the sandbox finished the copy without grading it. */
    public static final String SANDBOX_NOT_GRADED = "SANDBOX_NOT_GRADED";

    /** Reason of an ERROR when the configured sandbox result schema cannot carry a re-correction. */
    public static final String UNSUPPORTED_RESULT_SCHEMA = "UNSUPPORTED_RESULT_SCHEMA";

    /**
     * Copies the lists so the record cannot be changed from outside.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public AttemptRegrade {
        appliedCommentIds = List.copyOf(appliedCommentIds);
        feedback = feedback == null ? List.of() : List.copyOf(feedback);
    }

    /**
     * The commit of the snapshot, as the API reports it.
     * @return the snapshot commit, or null in local mode
     */
    public String snapshotSha() {
        return snapshot == null ? null : snapshot.sha();
    }

    /**
     * Returns this re-correction as lost: it stayed pending past the wait for its result.
     * @param at when it is declared lost
     * @return the same re-correction as an ERROR with reason {@link #RESULT_LOST}
     */
    public AttemptRegrade lost(Instant at) {
        return new AttemptRegrade(regradeId, attemptId, codeReviewId, baseCorrectionId, submittedSha,
                appliedCommentIds, snapshot, RegradeStatus.ERROR, null, null, List.of(), RESULT_LOST,
                requestedBy, requestedAt, at);
    }
}
