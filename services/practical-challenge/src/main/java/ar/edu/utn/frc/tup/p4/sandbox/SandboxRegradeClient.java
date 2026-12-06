package ar.edu.utn.frc.tup.p4.sandbox;

/**
 * Port to {@code POST /api/sandbox/admin/executions/{id}/regrade}: asks the sandbox for a new run of an
 * execution it already holds (same attempt, same content), used when a run ended in {@code INTERNAL_ERROR}.
 * The new run keeps the execution id and raises its {@code run_number}; it is announced with a new
 * {@code ExecutionCompleted}. It never consumes an attempt.
 */
@SuppressWarnings("PMD.CommentSize")
public interface SandboxRegradeClient {

    /**
     * Asks for a new run of an execution.
     * @param sandboxExecutionId the id of the execution the sandbox holds
     * @param idempotencyKey sent as {@code Idempotency-Key}; the same key answers the same regrade
     * @throws SandboxUnavailableException if the sandbox cannot be reached or answered with a retryable error
     * @throws SandboxRejectedException if the sandbox refused the regrade for good
     */
    void regrade(String sandboxExecutionId, String idempotencyKey);
}
