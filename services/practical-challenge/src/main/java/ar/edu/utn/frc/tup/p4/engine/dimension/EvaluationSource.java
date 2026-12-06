package ar.edu.utn.frc.tup.p4.engine.dimension;

/**
 * Where a dimension's score comes from.
 */
public enum EvaluationSource {

    /**
     * The score comes from actually running the solution in the
     * sandbox (the external runner).
     */
    SANDBOX,

    /**
     * The score comes from parsing the source's AST, without running
     * anything.
     */
    STATIC
}
