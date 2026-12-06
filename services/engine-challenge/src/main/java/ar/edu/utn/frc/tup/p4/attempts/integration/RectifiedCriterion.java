package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One rubric criterion or correction dimension reported in a practical grade rectification event.
 *
 * @param kind whether this entry represents a rubric criterion or a correction dimension
 * @param criterionId unique identifier of the criterion or dimension within the revision
 * @param label optional human-readable label
 * @param weight configured percentage weight
 * @param effectiveWeight redistributed weight applied to the grade, if published
 * @param score percentage score from 0 to 100
 * @param contribution weighted contribution reported by the source
 * @param minimum optional minimum score required, if any
 * @param minimumMet whether the criterion reached its minimum, if applicable
 * @param notApplicable whether the entry was excluded from the grade calculation
 * @param capped whether a dimension was zeroed by the correctness threshold cap (dimensions only)
 * @param source how the entry was evaluated, if known
 */
@SuppressWarnings("PMD.CommentSize")
public record RectifiedCriterion(
        Kind kind,
        @JsonProperty("criterion_id")
        String criterionId,
        String label,
        BigDecimal weight,
        @JsonProperty("effective_weight")
        BigDecimal effectiveWeight,
        BigDecimal score,
        BigDecimal contribution,
        BigDecimal minimum,
        @JsonProperty("minimum_met")
        Boolean minimumMet,
        @JsonProperty("not_applicable")
        boolean notApplicable,
        Boolean capped,
        CriterionSource source) {

    /** Maximum length of a criterion identifier, matching the persisted column. */
    public static final int MAX_CRITERION_ID_LENGTH = 100;
    /** Maximum score on the 0 to 100 scale. */
    public static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);
    /** Agreed dimension identifiers when {@link Kind#DIMENSION} is used. */
    public static final Set<String> DIMENSION_IDS = Set.of(
            "CORRECTNESS", "STYLE", "COMPLEXITY", "PERFORMANCE", "CUSTOM_CRITERIA");

    /**
     * Validates list-level and row-level invariants shared by event parsing and non-Kafka callers.
     * A {@code null} list is allowed for global/legacy rectifications; an empty list is rejected.
     *
     * @param criteria criterion or dimension breakdown list, or {@code null}
     * @return clear validation error message, or {@code null} when valid
     */
    public static String validateAll(List<RectifiedCriterion> criteria) {
        if (criteria == null) {
            return null;
        }
        if (criteria.isEmpty()) {
            return "criteria must not be empty";
        }
        Set<String> seenIds = new HashSet<>();
        Kind expectedKind = null;
        for (RectifiedCriterion item : criteria) {
            String error = validate(item);
            if (error != null) {
                return error;
            }
            if (expectedKind == null) {
                expectedKind = item.kind();
            } else if (item.kind() != expectedKind) {
                return "mixed kinds";
            }
            if (!seenIds.add(item.criterionId())) {
                return "duplicate criterion_id: " + item.criterionId();
            }
        }
        return null;
    }

    /**
     * Validates row-level value invariants shared by event parsing and non-Kafka callers.
     *
     * @param item criterion or dimension entry to validate
     * @return clear validation error message, or {@code null} when valid
     */
    public static String validate(RectifiedCriterion item) {
        if (item == null || item.criterionId() == null || item.criterionId().isBlank()
                || item.criterionId().length() > MAX_CRITERION_ID_LENGTH) {
            return "invalid criterion_id";
        }
        if (item.kind() == null) {
            return "invalid kind";
        }
        if (item.kind() == Kind.DIMENSION && !DIMENSION_IDS.contains(item.criterionId())) {
            return "invalid dimension id: " + item.criterionId();
        }
        if (item.capped() != null && item.kind() != Kind.DIMENSION) {
            return "capped is only allowed for dimensions";
        }
        if (item.weight() == null || item.contribution() == null || item.score() == null) {
            return "weight, score and contribution are required";
        }
        return validateRanges(item);
    }

    private static String validateRanges(RectifiedCriterion item) {
        if (!inPercentageRange(item.weight())) {
            return "weight out of range: " + item.weight();
        }
        if (item.effectiveWeight() != null && !inPercentageRange(item.effectiveWeight())) {
            return "effective_weight out of range: " + item.effectiveWeight();
        }
        if (!inPercentageRange(item.score())) {
            return "score out of range: " + item.score();
        }
        if (item.contribution().signum() < 0) {
            return "contribution must be non-negative: " + item.contribution();
        }
        if (item.minimum() != null && !inPercentageRange(item.minimum())) {
            return "minimum out of range: " + item.minimum();
        }
        return null;
    }

    private static boolean inPercentageRange(BigDecimal value) {
        return value.signum() >= 0 && value.compareTo(MAX_SCORE) <= 0;
    }

    /** Discriminator for entries in a rectified breakdown. */
    public enum Kind {
        /** A rubric criterion. */
        CRITERION,
        /** A correction engine dimension. */
        DIMENSION
    }
}
