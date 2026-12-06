package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.CodeReviewView;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The code review of an attempt as the caller reads it.
 *
 * @param published the published rounds, newest first
 * @param draft the caller's own draft, or null
 * @param gradingFeedback the same logical automatic feedback and, for teachers only, their private edits
 * @param summaries live summaries grouping published comments of this attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeReviewListResponse(@JsonProperty("published") List<CodeReviewResponse> published,
                                     @JsonProperty("draft") CodeReviewResponse draft,
                                     @JsonProperty("grading_feedback") GradingFeedbackResponse.View gradingFeedback,
                                     @JsonProperty("summaries") List<CodeReviewSummaryResponse> summaries) {

    /** Preserves the original teacher-review projection for consumers without automatic feedback. */
    public CodeReviewListResponse(List<CodeReviewResponse> published, CodeReviewResponse draft) {
        this(published, draft, null, List.of());
    }

    /** Preserves the projection with automatic feedback for callers without summaries. */
    public CodeReviewListResponse(List<CodeReviewResponse> published, CodeReviewResponse draft,
            GradingFeedbackResponse.View gradingFeedback) {
        this(published, draft, gradingFeedback, List.of());
    }

    /**
     * Maps the view to the answer.
     * @param view the view
     * @return the answer
     */
    public static CodeReviewListResponse from(CodeReviewView view) {
        return new CodeReviewListResponse(view.published().stream().map(CodeReviewResponse::from).toList(),
                view.draft() == null ? null : CodeReviewResponse.from(view.draft()),
                null,
                view.summaries().stream().map(CodeReviewSummaryResponse::from).toList());
    }
}
