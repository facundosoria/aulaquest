package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Lightweight correction projection; internal quality and published evaluator grade are not Motor's academic score.
 * @param attemptId the authorized attempt identifier
 * @param challengeId the challenge identifier
 * @param correctionId the stored correction identifier
 * @param evaluatedAt internal correction creation time, or latest LLM publication time
 * @param feedbackAvailable whether stored feedback is available
 * @param quality technical quality on the zero to one hundred scale, when graded
 * @param reason the stored reason for a nonstandard result
 * @param reviewAvailable whether correction detail can be read
 * @param scoreMax the maximum technical quality value
 * @param status the technical correction state
 * @param submissionAvailable whether submission review is configured without probing Git
 * @param summaryItems the limited student-safe feedback selection
 * @param verdict the technical pass or fail verdict, when known
 * @param gradingFeedback published evaluator grade and bounded guidance, without private drafts or comment arrays
 * @param failedCriteria required criteria that failed, with their measured score and threshold when available
 */
@SuppressWarnings("PMD.CommentSize")
public record CorrectionSummaryResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("correction_id") UUID correctionId,
        EngineResultStatus status, String verdict, CorrectionReason reason, BigDecimal quality,
        @JsonProperty("score_max") int scoreMax,
        @JsonProperty("summary_items") List<FeedbackItem> summaryItems,
        @JsonProperty("feedback_available") boolean feedbackAvailable,
        @JsonProperty("review_available") boolean reviewAvailable,
        @JsonProperty("submission_available") boolean submissionAvailable,
        @JsonProperty("evaluated_at") Instant evaluatedAt,
        @JsonProperty("grading_feedback") GradingFeedbackResponse.Summary gradingFeedback,
        @JsonProperty("failed_criteria") List<FailedCriterionResponse> failedCriteria) {

    /** Preserves the internal correction constructor for readers without published LLM feedback. */
    public CorrectionSummaryResponse(String attemptId, String challengeId, UUID correctionId, EngineResultStatus status,
            String verdict, CorrectionReason reason, BigDecimal quality, int scoreMax, List<FeedbackItem> summaryItems,
            boolean feedbackAvailable, boolean reviewAvailable, boolean submissionAvailable, Instant evaluatedAt) {
        this(attemptId, challengeId, correctionId, status, verdict, reason, quality, scoreMax, summaryItems,
                feedbackAvailable, reviewAvailable, submissionAvailable, evaluatedAt, null, null);
    }
}
