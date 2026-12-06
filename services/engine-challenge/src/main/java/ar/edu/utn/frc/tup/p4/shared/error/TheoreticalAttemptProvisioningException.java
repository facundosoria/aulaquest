package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Failed or unverifiable attempt opening at Tema 04. */
public class TheoreticalAttemptProvisioningException extends AttemptBusinessException {
    private static final long serialVersionUID = 1L;
    /** Tema 04 refused the opening: the student is outside the audience (#579). */
    public static final String NOT_AVAILABLE_FOR_STUDENT = EngineErrorCode.CHALLENGE_NOT_AVAILABLE_FOR_STUDENT.name();
    /** Tema 04 rejected the opening with a 4xx no retry clears.
     * 401, 403, 404, 408, 409 and 429 are classified apart. */
    public static final String REJECTED = "THEORETICAL_ATTEMPT_REJECTED";

    /** Creates a failed opening with a safe HTTP response.
     * @param code stable error code
     * @param status HTTP response status
     * @param detail safe error description
     */
    public TheoreticalAttemptProvisioningException(String code, HttpStatus status, String detail) {
        super(code, status, detail);
    }

    /** Creates a failed opening retaining its cause.
     * @param code stable error code
     * @param status HTTP response status
     * @param detail safe error description
     * @param cause original failure
     */
    public TheoreticalAttemptProvisioningException(String code, HttpStatus status, String detail, Throwable cause) {
        super(code, status, detail, cause);
    }

    /** Builds the 403 for a student outside the challenge audience.
     * @param cause the refusal Tema 04 answered
     * @return exception that answers the student with the 403
     */
    public static TheoreticalAttemptProvisioningException audienceRefusal(Throwable cause) {
        return new TheoreticalAttemptProvisioningException(NOT_AVAILABLE_FOR_STUDENT, HttpStatus.FORBIDDEN,
                "The challenge is not available for this student", cause);
    }
}
