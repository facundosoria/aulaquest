package ar.edu.utn.frc.tup.p4.sandbox;

/**
 * Port to the external sandbox execution service. Shaped so a real
 * adapter can replace {@link StubSandboxExecutionClient} without any
 * change to its callers: today it is a mocked, in-process call; a real
 * one would call {@code POST /api/sandbox/executions} (header
 * {@code Idempotency-Key}) through a gateway-routed {@code RestClient},
 * getting back a {@code 202 Accepted} with {@code QUEUED}/{@code queuePosition}.
 */
public interface SandboxExecutionClient {

    /**
     * Dispatches the merged solution and test files for execution in
     * the sandbox.
     * @param request the files and metadata of the execution to dispatch
     * @return the outcome of the dispatch, including the execution id
     * @throws SandboxUnavailableException if the sandbox cannot be reached
     */
    SandboxExecutionResult submitExecution(SandboxExecutionRequest request);
}
