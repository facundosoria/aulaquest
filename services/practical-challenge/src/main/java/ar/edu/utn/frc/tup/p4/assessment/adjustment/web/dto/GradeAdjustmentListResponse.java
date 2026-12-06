package ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.GradeView;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * The grade of an attempt as the professor reads it: the current revision and its adjustments.
 *
 * @param attemptId the attempt
 * @param currentRevision the revision of the current grade, 1 for the automatic correction
 * @param currentQuality the current grade, or null
 * @param requiredMinimumsMet the effective required minimums compliance: the newest revision's non-null
 *        override (inherited across subsequent global revisions), or the original global plan fact announced
 *        to the Motor when no criteria revision introduced an override, or {@code null} when no such fact exists;
 *        note that {@code minimums_waived} eligibility still depends on the original announced fact being
 *        {@code false}
 * @param adjustments the adjustments, newest first
 */
@SuppressWarnings("PMD.CommentSize")
public record GradeAdjustmentListResponse(@JsonProperty("attempt_id") String attemptId,
        @JsonProperty("current_revision") int currentRevision,
        @JsonProperty("current_quality") BigDecimal currentQuality,
        @JsonProperty("required_minimums_met") Boolean requiredMinimumsMet,
        @JsonProperty("adjustments") List<GradeAdjustmentResponse> adjustments) {

    /**
     * Maps the view to the answer.
     * @param view the view
     * @return the answer
     */
    public static GradeAdjustmentListResponse from(GradeView view) {
        return new GradeAdjustmentListResponse(view.attemptId(), view.currentRevision(), view.currentQuality(),
                view.requiredMinimumsMet(), view.adjustments().stream().map(GradeAdjustmentResponse::from).toList());
    }
}
