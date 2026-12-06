package ar.edu.utn.frc.tup.p4.composition.domain;

/**
 * The execution budget a composition is validated against. The values come from server configuration
 * ({@code app.composition}), so the number of components is a controlled resource limit and not a
 * pedagogical ceiling written into the schema.
 * @param maxComponents most component instances one composition may run
 * @param maxHttpServices most HTTP services one composition may run
 * @param maxSelectedComponents most components one evaluation may select to be graded
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition"})
public record CompositionLimits(int maxComponents, int maxHttpServices, int maxSelectedComponents) {

    /** HTTP services allowed until grading several of them is proven. */
    public static final int DEFAULT_MAX_HTTP_SERVICES = 1;

    /** Selected components allowed: what the Sandbox grades, {@code sandbox.composition.max-graded-components}. */
    public static final int DEFAULT_MAX_SELECTED_COMPONENTS = 4;

    /**
     * Creates the limits.
     * @param maxComponents most component instances, at least one
     * @param maxHttpServices most HTTP services, at least one
     * @param maxSelectedComponents most selected components, at least one
     * @throws IllegalArgumentException when a limit is below one
     */
    public CompositionLimits {
        if (maxComponents < 1) {
            throw new IllegalArgumentException("maxComponents must be at least 1");
        }
        if (maxHttpServices < 1) {
            throw new IllegalArgumentException("maxHttpServices must be at least 1");
        }
        if (maxSelectedComponents < 1) {
            throw new IllegalArgumentException("maxSelectedComponents must be at least 1");
        }
    }

    /**
     * Creates the limits with the default number of HTTP services and selected components.
     * @param componentBudget most component instances, at least one
     */
    public CompositionLimits(int componentBudget) {
        this(componentBudget, DEFAULT_MAX_HTTP_SERVICES, DEFAULT_MAX_SELECTED_COMPONENTS);
    }
}
