package ar.edu.utn.frc.tup.p4.assessment.regrade.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One teacher re-correction as the assigned professor reads it. It is never shown to the student.
 *
 * @param regradeId the re-correction
 * @param attemptId the attempt
 * @param codeReviewId the review whose suggestions were applied
 * @param baseCorrectionId the correction it is based on, or null
 * @param submittedSha the frozen submission the copy started from
 * @param appliedCommentIds the suggestions applied
 * @param regradeSnapshotSha the phase-2 snapshot, or null in local mode
 * @param status the lifecycle state
 * @param quality the grade the copy would get, or null
 * @param verdict the verdict, or null
 * @param feedback the feedback items for the teacher
 * @param errorReason the reason of an ERROR, or null
 * @param requestedByUserId the teacher who asked
 * @param requestedAt when it was asked
 * @param completedAt when it finished, or null while pending
 */
@SuppressWarnings("PMD.CommentSize")
public record RegradeResponse(@JsonProperty("regrade_id") UUID regradeId,
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("code_review_id") UUID codeReviewId,
        @JsonProperty("base_correction_id") UUID baseCorrectionId,
        @JsonProperty("submitted_sha") String submittedSha,
        @JsonProperty("applied_comment_ids") List<UUID> appliedCommentIds,
        @JsonProperty("regrade_snapshot_sha") String regradeSnapshotSha,
        RegradeStatus status, BigDecimal quality, Verdict verdict, List<FeedbackItem> feedback,
        @JsonProperty("error_reason") String errorReason,
        @JsonProperty("requested_by_user_id") String requestedByUserId,
        @JsonProperty("requested_at") Instant requestedAt,
        @JsonProperty("completed_at") Instant completedAt) {

    /**
     * Maps a stored re-correction to its answer.
     * @param regrade the re-correction
     * @return the answer
     */
    public static RegradeResponse from(AttemptRegrade regrade) {
        return new RegradeResponse(regrade.regradeId(), regrade.attemptId(), regrade.codeReviewId(),
                regrade.baseCorrectionId(), regrade.submittedSha(), regrade.appliedCommentIds(),
                regrade.snapshotSha(), regrade.status(), regrade.quality(), regrade.verdict(),
                regrade.feedback(), regrade.errorReason(), regrade.requestedBy(), regrade.requestedAt(),
                regrade.completedAt());
    }
}
