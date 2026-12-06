package ar.edu.utn.frc.tup.p4.engine;

/**
 * Overall outcome of one evaluation run, at the level of the whole
 * result rather than of a single dimension. See
 * {@link ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState} for the
 * per-dimension counterpart.
 */
public enum EngineResultStatus {

    /**
     * The runner answered, the solution compiled, and every dimension
     * that applies was scored. {@code quality} is final.
     */
    COMPLETED,

    /**
     * The runner answered but the solution did not compile. Only the
     * static dimensions were scored; there is no {@code quality}.
     */
    NO_COMPILE,

    /**
     * The runner did not answer in time (down or timed out). The static
     * dimensions were scored, the dynamic ones are
     * {@link ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState#PENDING_SANDBOX},
     * and there is no {@code quality} yet.
     */
    PARTIAL_PENDING,

    /**
     * The evaluation was given up: the sandbox never delivered a result after
     * all the retries, so it has no quality and needs the teacher's resolution.
     * The engine never produces it on its own; it only exists as the domain
     * counterpart of a stored {@code ERROR} correction.
     */
    ERROR
}
