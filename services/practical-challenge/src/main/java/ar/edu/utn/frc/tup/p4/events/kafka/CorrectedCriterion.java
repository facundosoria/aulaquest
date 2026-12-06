package ar.edu.utn.frc.tup.p4.events.kafka;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * One original criterion from a complete global plan or pinned LLM rubric, announced to Motor.
 * Motor recalculates the sum of {@code score * weight / 100}, rounded half up once to two decimals.
 * @param criterionId the rubric criterion identity, lowercase snake_case
 * @param label optional human-readable name
 * @param weight the original global percentage, or the redistributed one when a criterion was not applicable;
 *               all weights total 100 and Motor's recalculation equals the published grade
 * @param score the accepted score from 0 to 100, retaining its original decimal precision
 * @param source criterion evaluation source ({@code DETERMINISTIC} or {@code NON_DETERMINISTIC}), null for legacy
 * @param description public criterion description, null when unavailable
 * @param feedback student-visible criterion explanation, null when unavailable
 * @param scoringGuidance nullable full-score guidance
 */
@SuppressWarnings("PMD.CommentSize")
public record CorrectedCriterion(
        @JsonProperty("criterion_id") String criterionId,
        @JsonProperty("label") String label,
        @JsonProperty("weight") BigDecimal weight,
        @JsonProperty("score") BigDecimal score,
        @JsonProperty("source") String source,
        @JsonProperty("description") String description,
        @JsonProperty("feedback") String feedback,
        @JsonProperty("scoring_guidance") String scoringGuidance) {

    /**
     * Compatibility constructor without source, description, feedback or scoring guidance.
     * @param id the rubric criterion identity
     * @param name optional human-readable name
     * @param criterionWeight original or redistributed percentage
     * @param criterionScore accepted score
     */
    public CorrectedCriterion(String id, String name, BigDecimal criterionWeight, BigDecimal criterionScore) {
        this(id, name, criterionWeight, criterionScore, null, null, null, null);
    }

    /**
     * Compatibility constructor with scoring guidance.
     * @param id the rubric criterion identity
     * @param name optional human-readable name
     * @param criterionWeight original or redistributed percentage
     * @param criterionScore accepted score
     * @param guidance optional scoring guidance
     */
    public CorrectedCriterion(String id, String name, BigDecimal criterionWeight, BigDecimal criterionScore,
            String guidance) {
        this(id, name, criterionWeight, criterionScore, null, null, null, guidance);
    }
}
