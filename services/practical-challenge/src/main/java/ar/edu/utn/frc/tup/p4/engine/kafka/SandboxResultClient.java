package ar.edu.utn.frc.tup.p4.engine.kafka;

/**
 * Port to the claim check of the sandbox: the event only announces that a run
 * finished, and the full result is read from
 * {@code GET /api/sandbox/executions/{executionId}} through the gateway.
 */
public interface SandboxResultClient {

    /**
     * Fetches the full result of a finished run.
     * @param executionId the id of the run within the sandbox
     * @return the body of the sandbox's answer
     * @throws SandboxResultUnavailableException if the result cannot be read right now
     */
    default SandboxExecutionResultPayload fetchResult(String executionId) {
        return fetchResult(executionId, null);
    }

    /**
     * Fetches a finished run whose handoff may not be stored yet.
     * @param executionId the id of the run within the sandbox
     * @param correlationId durable owner correlation, or {@code null}
     * @return the body of the sandbox's answer
     * @throws SandboxResultUnavailableException if the result cannot be read right now
     */
    SandboxExecutionResultPayload fetchResult(String executionId, String correlationId);

    /**
     * Fetches the normalized v2 result of a finished run.
     * @param executionId the id of the run within the sandbox
     * @return the normalized result payload of the sandbox's answer
     * @throws SandboxResultUnavailableException if the result cannot be read right now
     */
    default SandboxNormalizedResultPayload fetchNormalizedResult(String executionId) {
        return fetchNormalizedResult(executionId, null);
    }

    /**
     * Fetches a normalized run whose handoff may not be stored yet.
     * @param executionId the id of the run within the sandbox
     * @param correlationId durable owner correlation, or {@code null}
     * @return the normalized result payload of the sandbox's answer
     * @throws SandboxResultUnavailableException if the result cannot be read right now
     */
    SandboxNormalizedResultPayload fetchNormalizedResult(String executionId, String correlationId);

    /**
     * Fetches the grading-job answer of a repository-referenced run.
     * @param executionId the id of the run within the sandbox
     * @return the grading-job payload of the sandbox's answer
     * @throws SandboxResultUnavailableException if the result cannot be read right now
     */
    default SandboxGradingJobPayload fetchGradingJobResult(String executionId) {
        return fetchGradingJobResult(executionId, null);
    }

    /**
     * Fetches a grading-job run whose handoff may not be stored yet.
     * @param executionId the id of the run within the sandbox
     * @param correlationId durable owner correlation, or {@code null}
     * @return the grading-job payload of the sandbox's answer
     * @throws SandboxResultUnavailableException if the result cannot be read right now
     */
    SandboxGradingJobPayload fetchGradingJobResult(String executionId, String correlationId);
}
