package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeValidationProblem;
import java.util.List;

/** Response of the anchor identity preview without persisting anything.
 * Carries the diff identity, the fingerprint of the OLD or NEW range,
 * whether it is valid, and the validation problems.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewAnchorPreviewResponse {
    /** Diff identity. */
    @JsonProperty("diff_hash")
    private String diffHash;
    /** Anchor fingerprint, null when the range is invalid. */
    @JsonProperty("fingerprint")
    private String fingerprint;
    /** Whether the anchor range is valid. */
    @JsonProperty("valid")
    private Boolean valid;
    /** Validation problems. */
    @JsonProperty("problems")
    private List<ReviewChallengeValidationProblem> problems;
}
