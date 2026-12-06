package ar.edu.utn.frc.tup.p4.engine.profile;

import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import lombok.Builder;
import lombok.Singular;
import lombok.Value;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/**
 * Rubric the engine scores a solution against, already resolved for
 * this evaluation. In Phase 1 the caller builds one in memory; once
 * persistence is wired in, it is resolved from
 * {@code EvaluationProfileEntity} by {@code profile_id} instead.
 */
@Value
@Builder
@SuppressWarnings("PMD.CommentSize")
public class EvaluationProfile {

    /**
     * Id of the profile, as stored in Profiles.
     */
    private final String id;

    /**
     * Version of the profile, so a result can be traced to the exact
     * rubric it was scored with.
     */
    private final int version;

    /**
     * Language the solution is expected to be written in. It selects
     * the sandbox image and the static analyzer.
     */
    private final ProgrammingLanguage language;

    /**
     * Id of the sandbox image the runner should use.
     */
    private final String sandboxImageId;

    /**
     * Minimum correctness score, 0-100, below which the quality does
     * not credit the other dimensions.
     */
    private final BigDecimal correctnessThreshold;

    /**
     * Weight of each dimension, 0-100, before renormalizing over the
     * dimensions that apply to this solution's language.
     */
    @Singular("weight")
    private final Map<DimensionType, BigDecimal> weights;

    /**
     * Style criteria that count for this rubric. A rubric that does not
     * choose evaluates all of them.
     */
    @Builder.Default
    private final Set<StyleCheck> styleChecks = StyleCheck.defaults();

    /**
     * Configurable criteria of this rubric, or {@code null} when it has none. A rubric without them is
     * evaluated exactly as before: the criteria dimension does not exist for it.
     */
    private final RubricDocument.Criteria criteria;

    /**
     * Whether the rubric has a criteria block to evaluate.
     * @return true when at least one criterion is configured
     */
    public boolean hasCriteria() {
        return criteria != null && criteria.items() != null && !criteria.items().isEmpty();
    }

    /**
     * Weight configured for a dimension.
     * @param dimensionType the dimension to look up
     * @return its configured weight, or zero if the profile does not
     *         mention it
     */
    public BigDecimal weightOf(DimensionType dimensionType) {
        return weights.getOrDefault(dimensionType, BigDecimal.ZERO);
    }
}
