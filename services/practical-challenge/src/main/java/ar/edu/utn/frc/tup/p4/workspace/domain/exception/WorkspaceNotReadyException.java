package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

/**
 * Thrown when an operation needs the student workspace of an attempt whose
 * repository does not exist yet: it is still being created in the background,
 * or its creation failed. The raw provider failure the old path produced
 * (a 502 or a misleading conflict) is replaced by this refusal, whose message
 * says what the caller can do: wait, or retry the attempt from the web.
 */
public class WorkspaceNotReadyException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Attempt whose workspace is not available.
     */
    private final String attemptId;

    /**
     * Creates the exception for an attempt that is not READY.
     * @param attempt the attempt id
     * @param status the provisioning status, PROVISIONING or FAILED
     */
    public WorkspaceNotReadyException(String attempt, ProvisioningStatus status) {
        super(status == ProvisioningStatus.FAILED
                ? "The student workspace of attempt " + attempt + " could not be prepared"
                : "The student workspace of attempt " + attempt + " is still being prepared");
        this.attemptId = attempt;
    }

    /**
     * Returns the attempt id.
     * @return the attempt id
     */
    public String getAttemptId() {
        return attemptId;
    }
}
