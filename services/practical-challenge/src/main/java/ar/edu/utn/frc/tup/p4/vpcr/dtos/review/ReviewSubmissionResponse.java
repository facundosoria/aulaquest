package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Response returned after a VPCR submission. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewSubmissionResponse {
    /** Public response identifier. */
    @JsonProperty("id")
    private UUID id;
    /** Submission identifier. */
    @JsonProperty("submission_id")
    private UUID submissionId;
    /** Attempt identifier. */
    @JsonProperty("attempt_id")
    private String attemptId;
    /** Submission summary. */
    @JsonProperty("summary")
    private String summary;
    /** Review decision. */
    @JsonProperty("decision")
    private String decision;
    /** Submission timestamp. */
    @JsonProperty("submitted_at")
    private Instant submittedAt;
    /** Submission status. */
    @JsonProperty("status")
    private String status;
    /** Submitted comments. */
    @JsonProperty("comments")
    private List<ReviewCommentResponse> comments;
    /** Automatic grade, absent while the submission has no grade. */
    @JsonProperty("grade")
    private Grade grade;

    /** Read-only grade information of a VPCR submission. */
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Grade {
        /** Automatic quality on the 0-100 scale. */
        @JsonProperty("quality")
        private BigDecimal quality;
        /** Grade source. */
        @JsonProperty("source")
        private String source;
        /** Grading timestamp. */
        @JsonProperty("graded_at")
        private Instant gradedAt;
    }
}
