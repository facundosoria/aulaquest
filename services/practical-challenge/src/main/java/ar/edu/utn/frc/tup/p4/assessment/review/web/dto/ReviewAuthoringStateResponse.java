package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewTestCase;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * The review the desktop code window reads and edits: its draft or latest published round, the
 * correction cases and the diff against the template.
 *
 * @param comments line comments of the round
 * @param summary closing summary, empty when the round has none
 * @param published whether the round was already sent
 * @param publishedAt moment it was sent, or null
 * @param tests visible cases of the correction
 * @param templateDiff bounded unified diff against the template, or null
 * @param templateDiffTruncated whether the diff was cut because the submission is larger than the bound
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewAuthoringStateResponse(
        @JsonProperty("comments") List<ReviewCommentResponse> comments,
        @JsonProperty("summary") String summary,
        @JsonProperty("published") boolean published,
        @JsonProperty("published_at") @JsonInclude(JsonInclude.Include.ALWAYS) Instant publishedAt,
        @JsonProperty("tests") List<ReviewTestCaseResponse> tests,
        @JsonProperty("template_diff") @JsonInclude(JsonInclude.Include.ALWAYS) String templateDiff,
        @JsonProperty("template_diff_truncated") boolean templateDiffTruncated) {

    /**
     * One correction case.
     * @param name safe display name
     * @param status PASSED, FAILED, SKIPPED or UNKNOWN
     * @param durationMs measured duration, or null
     * @param message safe failure hint, or null
     */
    public record ReviewTestCaseResponse(
            @JsonProperty("name") String name,
            @JsonProperty("status") String status,
            @JsonProperty("duration_ms") Long durationMs,
            @JsonProperty("message") String message) {

        /**
         * Maps a case of the application layer.
         * @param test the case
         * @return the response
         */
        public static ReviewTestCaseResponse from(ReviewTestCase test) {
            return new ReviewTestCaseResponse(test.name(), test.status(), test.durationMs(), test.message());
        }
    }
}
