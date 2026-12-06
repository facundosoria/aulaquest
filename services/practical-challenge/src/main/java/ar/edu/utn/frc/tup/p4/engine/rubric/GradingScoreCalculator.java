package ar.edu.utn.frc.tup.p4.engine.rubric;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Validates model criterion coverage and computes a grade using only the pinned rubric's weights.
 * This is arithmetic validation, not feedback sanitization, inference authentication or publication authorization.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.UnusedAssignment"})
public final class GradingScoreCalculator {

    /** Upper bound of criterion scores and denominator for percentage weights. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places of the final grade, consistent with the engine's persisted quality. */
    private static final int GRADE_SCALE = 2;

    /**
     * Validates the entire model result before computing any accepted grade.
     * No criterion may be omitted, duplicated or replaced; weights are never renormalized.
     * @param version exact rubric configuration selected for the attempt
     * @param scores untrusted model scores, in any order
     * @param summary untrusted model summary
     * @return calculated result for further safety and authority checks, not direct student publication
     */
    public CalculatedGrade calculate(GradingRubricVersion version, List<CriterionScore> scores, String summary) {
        if (version == null || scores == null) {
            throw new IllegalArgumentException("A pinned rubric version and criterion scores are required");
        }
        requireText(summary);
        List<GradingRubric.Criterion> criteria = version.rubric().criteria();
        if (scores.size() != criteria.size()) {
            throw new IllegalArgumentException("Model scores must cover exactly the pinned rubric criteria");
        }
        Map<String, CriterionScore> indexed = indexScores(scores);
        List<WeightedCriterion> weighted = criteria.stream().map(criterion -> weigh(criterion, indexed)).toList();
        BigDecimal grade = weighted.stream().map(WeightedCriterion::contribution)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(GRADE_SCALE, RoundingMode.HALF_UP);
        return new CalculatedGrade(version.versionId(), weighted, grade, summary);
    }

    private static Map<String, CriterionScore> indexScores(List<CriterionScore> scores) {
        Map<String, CriterionScore> indexed = new HashMap<>();
        for (CriterionScore score : scores) {
            if (score == null || score.criterionId() == null || indexed.putIfAbsent(score.criterionId(), score) != null) {
                throw new IllegalArgumentException("Model criterion identifiers must be present and unique");
            }
            BigDecimal value = score.score();
            if (value == null || value.signum() < 0 || value.compareTo(HUNDRED) > 0 || value.stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException("Model criterion scores must be integers between 0 and 100");
            }
            requireText(score.feedback());
        }
        return indexed;
    }

    private static WeightedCriterion weigh(GradingRubric.Criterion criterion, Map<String, CriterionScore> indexed) {
        CriterionScore score = indexed.get(criterion.id());
        if (score == null) {
            throw new IllegalArgumentException("Model scores must cover exactly the pinned rubric criteria");
        }
        BigDecimal contribution = score.score().multiply(criterion.weight()).divide(HUNDRED);
        return new WeightedCriterion(criterion.id(), score.score(), criterion.weight(), contribution,
                score.feedback(), score.scoringGuidance(), score.strengths(), score.improvements());
    }

    private static void requireText(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Model feedback and summary must not be blank");
        }
    }

    /**
     * Untrusted parsed model values; validation happens in {@link #calculate}.
     * This domain carrier is not a wire DTO and does not accept model-supplied weights or final grades.
     * @param criterionId requested rubric criterion identity
     * @param score model-proposed integer score, from 0 to 100
     * @param feedback untrusted explanation
     * @param scoringGuidance untrusted full-score guidance (v5+), null for legacy/v1-v4
     * @param strengths untrusted short strengths (v6), empty for earlier templates
     * @param improvements untrusted short improvements (v6), empty for earlier templates
     */
    public record CriterionScore(String criterionId, BigDecimal score, String feedback, String scoringGuidance,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> strengths,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> improvements) {

        /** Copies the lists so a retained score cannot change; absent lists are empty. */
        public CriterionScore {
            strengths = strengths == null ? List.of() : List.copyOf(strengths);
            improvements = improvements == null ? List.of() : List.copyOf(improvements);
        }

        /**
         * Compatibility constructor without strengths and improvements (v1-v5).
         * @param id requested rubric criterion identity
         * @param proposedScore model-proposed integer score, from 0 to 100
         * @param explanation untrusted explanation
         * @param guidance untrusted full-score guidance, or null
         */
        public CriterionScore(String id, BigDecimal proposedScore, String explanation, String guidance) {
            this(id, proposedScore, explanation, guidance, List.of(), List.of());
        }

        /**
         * Compatibility constructor without scoring guidance (legacy/v1-v4).
         * @param id requested rubric criterion identity
         * @param proposedScore model-proposed integer score, from 0 to 100
         * @param explanation untrusted explanation
         */
        public CriterionScore(String id, BigDecimal proposedScore, String explanation) {
            this(id, proposedScore, explanation, null);
        }
    }

    /**
     * One criterion in rubric order, retaining exact contribution precision until the final sum.
     * @param criterionId criterion identity
     * @param score validated integer score
     * @param weight percentage taken from the pinned rubric, never the model
     * @param contribution exact weighted contribution, without intermediate rounding
     * @param feedback untrusted feedback requiring safety checks before publication
     * @param scoringGuidance untrusted full-score guidance (v5+), null for legacy/v1-v4
     * @param strengths untrusted short strengths (v6), empty for earlier templates
     * @param improvements untrusted short improvements (v6), empty for earlier templates
     */
    public record WeightedCriterion(String criterionId, BigDecimal score, BigDecimal weight,
                                    BigDecimal contribution, String feedback, String scoringGuidance,
                                    List<String> strengths, List<String> improvements) {

        /** Copies the lists; absent lists are empty. */
        public WeightedCriterion {
            strengths = strengths == null ? List.of() : List.copyOf(strengths);
            improvements = improvements == null ? List.of() : List.copyOf(improvements);
        }

        /**
         * Compatibility constructor without strengths and improvements (v1-v5).
         * @param id criterion identity
         * @param criterionScore validated integer score
         * @param criterionWeight percentage taken from the pinned rubric, never the model
         * @param exactContribution exact weighted contribution, without intermediate rounding
         * @param explanation untrusted feedback requiring safety checks before publication
         * @param guidance untrusted full-score guidance, or null
         */
        public WeightedCriterion(String id, BigDecimal criterionScore, BigDecimal criterionWeight,
                                 BigDecimal exactContribution, String explanation, String guidance) {
            this(id, criterionScore, criterionWeight, exactContribution, explanation, guidance, List.of(), List.of());
        }

        /**
         * Compatibility constructor without scoring guidance (legacy/v1-v4).
         * @param id criterion identity
         * @param criterionScore validated integer score
         * @param criterionWeight percentage taken from the pinned rubric, never the model
         * @param exactContribution exact weighted contribution, without intermediate rounding
         * @param explanation untrusted feedback requiring safety checks before publication
         */
        public WeightedCriterion(String id, BigDecimal criterionScore, BigDecimal criterionWeight,
                                 BigDecimal exactContribution, String explanation) {
            this(id, criterionScore, criterionWeight, exactContribution, explanation, null);
        }
    }

    /**
     * Arithmetic result only; it is not a persisted or published correction.
     * @param rubricVersionId exact rubric version used by the calculation
     * @param criteria criteria with backend-calculated contributions
     * @param grade final weighted sum rounded half up to two decimal places
     * @param summary untrusted feedback requiring safety checks before publication
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public record CalculatedGrade(UUID rubricVersionId, List<WeightedCriterion> criteria, BigDecimal grade, String summary) {

        /** Prevents mutation of calculated criteria after validation. */
        public CalculatedGrade {
            criteria = List.copyOf(criteria);
        }
    }
}
