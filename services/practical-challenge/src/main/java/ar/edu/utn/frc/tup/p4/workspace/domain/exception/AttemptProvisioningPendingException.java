package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * Thrown when {@code POST /attempts} waited the configured time and the student
 * workspace of the attempt is still being prepared. The attempt row exists and
 * the background job keeps working on it, so the caller can ask again later: a
 * replay of the same attempt id resumes the same row instead of creating a new
 * repository.
 */
public class AttemptProvisioningPendingException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Attempt whose workspace is still being prepared.
     */
    private final String attemptId;

    /**
     * Seconds the caller is told to wait before asking again.
     */
    private final int retryAfterSeconds;

    /**
     * Creates the exception for an attempt that did not become READY in time.
     * @param attempt the attempt id
     * @param seconds the seconds to send in {@code Retry-After}
     */
    public AttemptProvisioningPendingException(String attempt, int seconds) {
        super("The student workspace of attempt " + attempt + " is still being prepared");
        this.attemptId = attempt;
        this.retryAfterSeconds = seconds;
    }

    /**
     * Returns the attempt id.
     * @return the attempt id
     */
    public String getAttemptId() {
        return attemptId;
    }

    /**
     * Returns the seconds the caller should wait.
     * @return the {@code Retry-After} seconds
     */
    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
