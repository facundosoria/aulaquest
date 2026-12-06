package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Tema 04's current correction for an attempt, with the revision of its grade
 * (contract G04-Motor v0.5, section 7).
 *
 * @param attemptId correction owner
 * @param status remote correction state
 * @param quality current academic score
 * @param gradeRevision source revision of {@code quality}, absent before Tema 04 supported rectifications
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record TheoreticalCorrectionResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("status")
        String status,

        @JsonProperty("quality")
        BigDecimal quality,

        @JsonProperty("grade_revision")
        Integer gradeRevision) {

    /** Correction without a grade revision.
     * @param attemptIdParam correction owner
     * @param statusParam remote correction state
     * @param qualityParam final academic score
     */
    public TheoreticalCorrectionResponse(UUID attemptIdParam, String statusParam, BigDecimal qualityParam) {
        this(attemptIdParam, statusParam, qualityParam, null);
    }
}
