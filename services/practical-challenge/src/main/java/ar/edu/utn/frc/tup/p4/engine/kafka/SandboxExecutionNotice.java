package ar.edu.utn.frc.tup.p4.engine.kafka;

import lombok.Value;

/**
 * A validated {@code EXECUTION_COMPLETED} notice in the engine's terms.
 */
@Value
public class SandboxExecutionNotice {

    /**
     * Id of the run within the sandbox, in canonical UUID form.
     */
    private final String executionId;

    /**
     * Terminal status of the run.
     */
    private final SandboxExecutionStatus status;

    /** Attempt or correlation key that submitted this sandbox execution. */
    private final String attemptId;
}
