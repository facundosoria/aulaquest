package ar.edu.utn.frc.tup.p4.engine.dimension;

/**
 * Scores one dimension of a solution. There is exactly one
 * implementation per {@link DimensionType}; together they cover the
 * four dimensions the engine evaluates.
 */
@SuppressWarnings("PMD.CommentSize")
public interface Evaluator {

    /**
     * The dimension this evaluator scores.
     * @return the dimension type
     */
    DimensionType dimensionType();

    /**
     * Where this evaluator's score comes from.
     * @return the evaluation source
     */
    EvaluationSource source();

    /**
     * Scores the dimension for one solution.
     * @param context the static and dynamic data available for this
     *        solution
     * @return the raw score, before the profile's weights are applied
     */
    DimensionScore evaluate(EvaluationContext context);

    /**
     * Whether this dimension exists for a rubric. The four original dimensions always do; the criteria
     * dimension only exists for rubrics that configure it, so the others are evaluated exactly as before.
     * @param profile the rubric
     * @return true when the dimension is part of the rubric
     */
    default boolean appliesTo(ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile profile) {
        return true;
    }
}
