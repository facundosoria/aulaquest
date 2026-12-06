package ar.edu.utn.frc.tup.p4.attempts.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Practical rubric criterion as the correction publishes it.
 *
 * <p>The configured {@code weight} is what the professor authored and always sums to 100.
 * When Practical excludes a criterion, the grade uses the original applicable weights and
 * rounds only their weighted average. Published effective weights are retained for display,
 * but their redistribution may already be rounded.
 *
 * @param criterionId unique identifier, at most 100 characters
 * @param label optional label, at most 255 characters
 * @param weight configured percentage weight, greater than zero
 * @param score percentage score, from 0 to 100
 * @param description optional public text that explains the criterion, or null
 * @param source how the criterion was evaluated, or null when the correction published none
 * @param effectiveWeight weight applied after redistributing the criteria that do not apply,
 *        or null when the correction published none
 * @param notApplicable whether the criterion was excluded from the grade
 * @param minimum optional minimum the criterion had to reach, from 0 to 100, or null
 * @param minimumMet whether the criterion reached its minimum; null when it had none
 * @param feedback optional published explanation of the criterion result, or null
 * @param scoringGuidance optional guidance explaining how the criterion is scored, or null
 * @param feedbackLanguage optional language of the criterion feedback ({@code es}, {@code en}, {@code pt}), or null
 */
@SuppressWarnings("PMD.CommentSize")
public record CriterionScore(String criterionId, String label, BigDecimal weight, BigDecimal score,
        String description, CriterionSource source, BigDecimal effectiveWeight, boolean notApplicable,
        BigDecimal minimum, Boolean minimumMet, String feedback, String scoringGuidance, String feedbackLanguage) {

    /** Maximum length of a criterion identifier, matching the persisted column. */
    private static final int MAX_CRITERION_ID_LENGTH = 100;

    /** Maximum length of a criterion label, matching the persisted column. */
    private static final int MAX_LABEL_LENGTH = 255;

    /** Exactly the full rubric weight. */
    private static final BigDecimal FULL_WEIGHT = BigDecimal.valueOf(100);

    /** Scale of the resulting weighted score. */
    private static final int RESULT_SCALE = 2;

    /**
     * Compatibility constructor for a correction that publishes no detail yet.
     *
     * @param id unique identifier
     * @param criterionLabel optional label
     * @param configuredWeight configured percentage weight
     * @param percentageScore percentage score
     */
    public CriterionScore(String id, String criterionLabel, BigDecimal configuredWeight,
            BigDecimal percentageScore) {
        this(id, criterionLabel, configuredWeight, percentageScore, null, null, null, false, null, null, null,
                null, null);
    }

    /** Rejects values that cannot describe a single criterion. */
    public CriterionScore {
        if (criterionId == null || criterionId.isBlank()) {
            throw new IllegalArgumentException("criterionId is required");
        }
        if (criterionId.length() > MAX_CRITERION_ID_LENGTH) {
            throw new IllegalArgumentException("criterionId exceeds " + MAX_CRITERION_ID_LENGTH + " characters");
        }
        if (label != null && label.length() > MAX_LABEL_LENGTH) {
            throw new IllegalArgumentException("label exceeds " + MAX_LABEL_LENGTH + " characters");
        }
        if (weight == null || weight.signum() <= 0) {
            throw new IllegalArgumentException("weight must be greater than zero for " + criterionId);
        }
        if (score == null || score.signum() < 0 || score.compareTo(FULL_WEIGHT) > 0) {
            throw new IllegalArgumentException("score must be between 0 and 100 for " + criterionId);
        }
        if (effectiveWeight != null && (effectiveWeight.signum() < 0 || effectiveWeight.compareTo(FULL_WEIGHT) > 0)) {
            throw new IllegalArgumentException("effectiveWeight must be between 0 and 100 for " + criterionId);
        }
        if (minimum != null && (minimum.signum() < 0 || minimum.compareTo(FULL_WEIGHT) > 0)) {
            throw new IllegalArgumentException("minimum must be between 0 and 100 for " + criterionId);
        }
    }

    /**
     * Whether the criterion reached its minimum.
     *
     * <p>A criterion without a minimum cannot report it, so the published flag is
     * ignored and null is returned.
     *
     * @return the published flag, or null when the criterion had no minimum
     */
    @Override
    public Boolean minimumMet() {
        return minimum == null ? null : minimumMet;
    }

    /**
     * Weight this criterion actually carries in the grade.
     *
     * <p>The published effective weight wins. An excluded criterion carries none, even when the
     * correction left its effective weight implicit, because its configured weight was
     * redistributed over the criteria that do apply.
     *
     * @return the weight applied to this criterion
     */
    public BigDecimal appliedWeight() {
        if (effectiveWeight != null) {
            return effectiveWeight;
        }
        return notApplicable ? BigDecimal.ZERO : weight;
    }

    /**
     * Contribution using the published applied weight, without additional rounding.
     *
     * <p>When redistribution rounded that weight, this value is explanatory only.
     * The grade uses the original applicable weights instead.
     *
     * @return {@code score * appliedWeight / 100} without rounding
     */
    public BigDecimal contribution() {
        return score.multiply(appliedWeight()).movePointLeft(RESULT_SCALE);
    }

    /** Validates the rubric and rounds its exact total once, with HALF_UP.
     *
     * <p>A breakdown containing excluded criteria carries the complete original plan. Its
     * configured weights must sum to 100; only applicable weights enter the weighted average.
     * Applicable criteria must still publish their effective weights for the stored breakdown.
     * Without excluded criteria, the published applied weights must sum to 100.
     *
     * @param criteria original plan or published applicable breakdown
     * @return weighted percentage with scale 2
     * @throws IllegalArgumentException when the rubric is invalid
     */
    public static BigDecimal weightedScore(List<CriterionScore> criteria) {
        if (criteria == null || criteria.isEmpty()) {
            throw new IllegalArgumentException("criteria is required");
        }
        boolean redistributed = criteria.stream().anyMatch(criterion -> criterion != null && criterion.notApplicable());
        Set<String> criterionIds = new HashSet<>();
        BigDecimal weightSum = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        for (CriterionScore criterion : criteria) {
            if (criterion == null) {
                throw new IllegalArgumentException("criteria must not contain null elements");
            }
            if (!criterionIds.add(criterion.criterionId())) {
                throw new IllegalArgumentException("duplicated criterionId: " + criterion.criterionId());
            }
            weightSum = weightSum.add(redistributed ? criterion.weight() : criterion.appliedWeight());
            total = total.add(criterion.contribution());
        }
        if (weightSum.compareTo(FULL_WEIGHT) != 0) {
            throw new IllegalArgumentException("criterion weights must add up to 100, got " + weightSum.toPlainString());
        }
        return redistributed ? redistributedScore(criteria) : total.setScale(RESULT_SCALE, RoundingMode.HALF_UP);
    }

    /** Calculates from original weights, avoiding rounded redistribution at half-cent ties.
     * @param criteria validated complete original plan
     * @return applicable weighted average, rounded once
     */
    private static BigDecimal redistributedScore(List<CriterionScore> criteria) {
        BigDecimal applicableWeight = BigDecimal.ZERO;
        BigDecimal weightedTotal = BigDecimal.ZERO;
        for (CriterionScore criterion : criteria) {
            if (!criterion.notApplicable()) {
                if (criterion.effectiveWeight() == null) {
                    throw new IllegalArgumentException("Applicable criterion needs an effective weight after redistribution");
                }
                applicableWeight = applicableWeight.add(criterion.weight());
                weightedTotal = weightedTotal.add(criterion.score().multiply(criterion.weight()));
            }
        }
        if (applicableWeight.signum() == 0) {
            throw new IllegalArgumentException("criteria must contain an applicable criterion");
        }
        return weightedTotal.divide(applicableWeight, RESULT_SCALE, RoundingMode.HALF_UP);
    }
}
