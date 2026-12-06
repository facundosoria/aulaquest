package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/** Request used to submit a VPCR review. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewSubmissionRequest {
    /** Attempt identifier. */
    @JsonIgnore
    private String attemptId;
    /** Submission summary. */
    @JsonProperty("summary")
    private String summary;
    /** Review decision. */
    @JsonProperty("decision")
    private String decision;
    /** Submitted comments. */
    @JsonProperty("comments")
    private List<ReviewCommentInput> comments;
    /** Client idempotency key. */
    @JsonIgnore
    private String idempotencyKey;
}
