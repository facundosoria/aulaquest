package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * A valid rubric with every default filled in, and the weights the engine will really use.
 *
 * @param document the rubric, complete: importances, parameters and policies all set
 * @param effective the effective weights
 */
@SuppressWarnings("PMD.CommentSize")
public record NormalizedRubric(RubricDocument document, EffectiveWeights effective) {

    /**
     * Weights the engine uses once the dimensions and criteria that do not apply are left out.
     *
     * @param dimensions share of the final grade of each dimension, which adds up to exactly 100.00
     * @param items share of every criterion of the block
     */
    public record EffectiveWeights(Map<String, BigDecimal> dimensions, List<ItemWeight> items) {
    }

    /**
     * Share of one criterion.
     *
     * @param criterionId id of the criterion
     * @param enabled whether it was enabled in the rubric
     * @param applicability whether it applies to the language
     * @param weightInBlock percentage of the criteria block, 0 when it is disabled or does not apply
     * @param weightOfTotal percentage of the final grade
     */
    public record ItemWeight(String criterionId, boolean enabled, Applicability applicability,
            BigDecimal weightInBlock, BigDecimal weightOfTotal) {
    }
}
