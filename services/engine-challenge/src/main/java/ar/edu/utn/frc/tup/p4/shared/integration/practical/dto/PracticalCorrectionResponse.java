package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Recovery projection of Tema 05's existing correction GET.
 * @param attemptId correction owner
 * @param status remote correction state
 * @param quality final academic score, absent when ungraded
 * @param correctionId returned correction, or null (#316)
 * @param requiredMinimumsMet strict raw boolean, absent for legacy
 * @param gradingPlan original global numeric breakdown, absent for legacy
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record PracticalCorrectionResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,
        @JsonProperty("status")
        String status,
        @JsonProperty("quality")
        BigDecimal quality,
        @JsonProperty("correction_id")
        String correctionId,
        @JsonProperty("required_minimums_met")
        JsonNode requiredMinimumsMet,
        @JsonProperty("grading_plan")
        JsonNode gradingPlan) {

    /** Rejects non-boolean values, including explicit null. */
    public PracticalCorrectionResponse {
        if (requiredMinimumsMet != null && !requiredMinimumsMet.isBoolean()) {
            throw new IllegalArgumentException("Required minimums must be an explicit boolean when supplied");
        }
    }

    /** Converts only the validated optional wire fact.
     * @return explicit constraint, or null for an absent legacy field
     */
    public Boolean minimumsMet() {
        return requiredMinimumsMet == null ? null : requiredMinimumsMet.booleanValue();
    }

    /** Response without a global grading plan.
     * @param owner correction owner
     * @param remoteStatus remote status
     * @param score original grade
     * @param reference correction identity
     * @param minimums original optional constraint
     */
    public PracticalCorrectionResponse(UUID owner, String remoteStatus, BigDecimal score, String reference,
            JsonNode minimums) {
        this(owner, remoteStatus, score, reference, minimums, null);
    }

    /** Legacy response with its original correction identity.
     * @param owner owning attempt
     * @param remoteStatus remote status
     * @param score original grade
     * @param reference original correction identity
     */
    public PracticalCorrectionResponse(UUID owner, String remoteStatus, BigDecimal score, String reference) {
        this(owner, remoteStatus, score, reference, null);
    }

    /**
     * Response without a correction reference.
     *
     * @param attemptIdParam correction owner
     * @param statusParam remote correction state
     * @param qualityParam final academic score, absent when ungraded
     */
    public PracticalCorrectionResponse(UUID attemptIdParam, String statusParam, BigDecimal qualityParam) {
        this(attemptIdParam, statusParam, qualityParam, null);
    }
}
