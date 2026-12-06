package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A teacher's additional observation within the same automatic feedback, without a
 * replacement patch.
 *
 * @param criterionId supplied criterion identity
 * @param path submitted file path
 * @param startLine first line of the inclusive range
 * @param endLine last line of the inclusive range
 * @param body explanatory guidance
 */
@SuppressWarnings("PMD.CommentSize")
public record AddGradingFeedbackCommentRequest(@JsonProperty("criterion_id") String criterionId,
                                              @JsonProperty("path") String path,
                                              @JsonProperty("start_line") Integer startLine,
                                              @JsonProperty("end_line") Integer endLine,
                                              @JsonProperty("body") String body) {
    /** Rejects unsupported fields under permissive application mappers. */
    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
        throw new IllegalArgumentException("Unsupported grading feedback comment field");
    }
}
