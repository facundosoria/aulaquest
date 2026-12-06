package ar.edu.utn.frc.tup.p4.engine.dimension;

/**
 * One of the axes the engine scores a solution on.
 */
@SuppressWarnings("PMD.CommentSize")
public enum DimensionType {

    /**
     * How many of the secret test cases the solution passes. The most
     * important dimension: it caps the others.
     */
    CORRECTNESS,

    /**
     * Execution time and memory of the solution, read from the runner's
     * per-case metrics.
     */
    PERFORMANCE,

    /**
     * Structural complexity of the source (nesting, branching), read
     * from the static AST.
     */
    COMPLEXITY,

    /**
     * Naming and method-size conventions of the source, read from the
     * static AST.
     */
    STYLE,

    /**
     * The configurable criteria block of the rubric: a list of semantic criteria, each with its own
     * importance and parameters, scored on the solution's files. It exists only for rubrics that
     * configure it.
     */
    CUSTOM_CRITERIA
}
