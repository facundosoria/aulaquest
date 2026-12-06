package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Carries a validated problem returned by Tema 05, so the caller
 * receives the original cause.
 */
public class PracticalAttemptProblemException extends PracticalAttemptProvisioningException {

    private static final long serialVersionUID = 1L;

    /** Code of a workspace still being prepared after Tema 05 accepted the attempt. */
    private static final String WORKSPACE_PROVISIONING = "PRACTICAL_WORKSPACE_PROVISIONING";

    /** Validated problem returned by Tema 05. */
    private final transient ProblemDetail problem;

    /** Retry delay advertised by Tema 05, or null. */
    private final String retryAfter;

    /** Creates a passthrough error for a structured Tema 05 problem.
     * @param internalStatus status used by the engine retry policy
     * @param problemDetail validated problem returned by Tema 05
     * @param retryHint Retry-After header returned by Tema 05, or null
     * @param cause transport failure that carried the problem
     */
    public PracticalAttemptProblemException(
            HttpStatus internalStatus, ProblemDetail problemDetail, String retryHint, Throwable cause) {
        super("PRACTICAL_ATTEMPT_PROBLEM", internalStatus, problemDetail.getDetail(), cause);
        this.problem = problemDetail;
        this.retryAfter = retryHint;
    }

    /** Returns the validated problem returned by Tema 05.
     * @return problem with its original status and members
     */
    public ProblemDetail getProblem() {
        return problem;
    }

    /** @return Retry-After header returned by Tema 05, or null */
    public String getRetryAfter() {
        return retryAfter;
    }

    /** A workspace still being prepared was accepted, so its status must be
     * verified; every other validated problem is the definitive answer.
     * @return true only for an accepted ongoing workspace
     */
    @Override
    public boolean isAmbiguousOutcome() {
        return getStatus() == HttpStatus.SERVICE_UNAVAILABLE
                && problem.getProperties() != null
                && WORKSPACE_PROVISIONING.equals(problem.getProperties().get("code"));
    }

    /** The validated problem carries the actionable upstream cause, so callers
     * persist and report that code instead of the generic pass-through code.
     * @return validated upstream {@code code}, or the engine code when absent
     */
    @Override
    public String upstreamCode() {
        Object upstream = problem.getProperties() == null
                ? null : problem.getProperties().get("code");
        return upstream instanceof String code && !code.isBlank() ? code : super.upstreamCode();
    }

    /** Status of a definitive 4xx refusal; 429 and 5xx are retryable and keep none.
     * @return the problem's definitive 4xx status, or null
     */
    @Override
    public Integer upstreamHttpStatus() {
        int status = problem.getStatus();
        boolean definitive = status >= HttpStatus.BAD_REQUEST.value()
                && status < HttpStatus.INTERNAL_SERVER_ERROR.value()
                && status != HttpStatus.TOO_MANY_REQUESTS.value();
        return definitive ? status : null;
    }
}
