package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates an unsuccessful or unverifiable attempt provisioning call to Tema 05. */
public class PracticalAttemptProvisioningException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Whether the pending attempt must be closed instead of retried. */
    private final boolean terminalFailure;

    /** Creates a provisioning error with a stable API status and code.
     * @param code stable machine-readable error code
     * @param status public HTTP status
     * @param detail safe client-facing detail
     */
    public PracticalAttemptProvisioningException(String code, HttpStatus status, String detail) {
        this(code, status, detail, null, false);
    }

    /** Creates a provisioning error preserving its cause.
     * @param code stable machine-readable error code
     * @param status public HTTP status
     * @param detail safe client-facing detail
     * @param cause downstream or transport failure
     */
    public PracticalAttemptProvisioningException(
            String code, HttpStatus status, String detail, Throwable cause) {
        this(code, status, detail, cause, false);
    }

    /** Creates a provisioning error that decides whether the attempt must be closed.
     * @param code stable machine-readable error code
     * @param status public HTTP status
     * @param detail safe client-facing detail
     * @param cause downstream or transport failure, or null
     * @param mustCloseProvisioning when retrying the same attempt cannot succeed
     */
    public PracticalAttemptProvisioningException(
            String code, HttpStatus status, String detail, Throwable cause, boolean mustCloseProvisioning) {
        super(code, status, detail, cause);
        terminalFailure = mustCloseProvisioning;
    }

    /** Tells whether the outcome is ambiguous and the workspace must be checked.
     * @return true for the retryable dependency or conflict outcomes
     */
    public boolean isAmbiguousOutcome() {
        return getStatus() == HttpStatus.SERVICE_UNAVAILABLE || getStatus() == HttpStatus.CONFLICT;
    }

    /** Tells whether the failure is terminal for the pending attempt, so it must be
     * closed instead of resumed: retrying the same remote identity can never succeed.
     * @return true when the attempt must be closed as cancelled
     */
    public boolean closesProvisioning() {
        return terminalFailure;
    }

    /** Stable code reported for this failure: the validated upstream code when the
     * failure carries one, else the engine code of this exception.
     * @return machine-readable failure code to persist and log
     */
    public String upstreamCode() {
        return getCode();
    }

    /** HTTP status of the validated 4xx problem Tema 05 answered.
     * @return upstream 4xx status, or null when there is no such problem
     */
    public Integer upstreamHttpStatus() {
        return null;
    }
}
