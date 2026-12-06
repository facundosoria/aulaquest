package ar.edu.utn.frc.tup.p4.exceptions;

import java.util.Map;

/**
 * Thrown when a teacher asks to requeue a given-up correction that already has a Sandbox run. The Sandbox
 * answers the same content with the same run, in its final state (a failed run is terminal), and has no
 * on-demand re-execution, so putting the correction back in the queue could only read that run again.
 * Only a correction whose hand-over never reached the Sandbox (no run id) can be requeued.
 */
@SuppressWarnings("PMD.CommentSize")
public class CorrectionHasSandboxRunException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Id of the Sandbox run the correction already has.
     */
    private final String sandboxExecutionId;

    /**
     * Creates the exception with the run that makes the request impossible.
     * @param correctionId the id of the correction that was asked for
     * @param runId the id of the run the correction already has
     */
    public CorrectionHasSandboxRunException(String correctionId, String runId) {
        super("Correction " + correctionId + " cannot be requeued: the Sandbox already holds run "
                + runId + " for this attempt. The Sandbox answers the same content with the same run, "
                + "in its final state, and never runs it again, so requeueing would only read that run. "
                + "Only a correction whose hand-over never reached the Sandbox can be requeued");
        this.sandboxExecutionId = runId;
    }

    /**
     * Parameters of the problem body.
     * @return the run id, under its snake_case wire name
     */
    public Map<String, Object> params() {
        return Map.of("sandbox_execution_id", sandboxExecutionId);
    }
}
