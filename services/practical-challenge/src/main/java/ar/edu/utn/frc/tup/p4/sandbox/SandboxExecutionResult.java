package ar.edu.utn.frc.tup.p4.sandbox;

import lombok.Builder;
import lombok.Value;

/**
 * Outcome of dispatching an execution to the sandbox: its
 * {@code 202 Accepted} response, {@code { executionId, status, queuePosition }}.
 */
@Value
@Builder
public class SandboxExecutionResult {

    /**
     * Id assigned to the execution by the sandbox service.
     */
    private final String executionId;

    /**
     * Status of the dispatch, always {@code QUEUED} for a {@code 202}.
     */
    private final SandboxDispatchStatus status;

    /**
     * Position of this execution in the sandbox's queue.
     */
    private final Integer queuePosition;
}
