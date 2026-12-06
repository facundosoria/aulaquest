package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/**
 * Refuses practical challenge authoring when the author's Git identity cannot
 * be confirmed through Tema 05. A confirmed missing identity answers 422;
 * every dependency or protocol failure stays a sanitized 503.
 */
public final class PracticalAuthoringEligibilityException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Public code for a professor without a complete active Git identity. */
    public static final String GIT_NOT_CONFIGURED = "PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED";

    /** Public code for a course cohort without a linked Git organization. */
    public static final String COURSE_GIT_NOT_CONFIGURED = "PRACTICAL_COURSE_GIT_NOT_CONFIGURED";

    /** Public code for an eligibility check that could not be completed. */
    public static final String UNAVAILABLE_CODE = "PRACTICAL_AUTHORING_ELIGIBILITY_UNAVAILABLE";

    /** Whether the answer is a confirmed rejection or an unavailable dependency. */
    private final HttpStatus status;

    /** Stable code the UI reads. */
    private final String code;

    private PracticalAuthoringEligibilityException(
            HttpStatus httpStatus, String errorCode, String detail, Throwable cause) {
        super(detail, cause);
        this.status = httpStatus;
        this.code = errorCode;
    }

    /** Creates the confirmed missing-identity rejection.
     * @return 422 error with the stable Git identity code
     */
    public static PracticalAuthoringEligibilityException gitNotConfigured() {
        return new PracticalAuthoringEligibilityException(HttpStatus.UNPROCESSABLE_ENTITY, GIT_NOT_CONFIGURED,
                "The professor must link a complete Git identity before authoring a practical challenge.", null);
    }

    /** Creates the confirmed missing course Git organization rejection.
     * @return 422 error with the stable course Git configuration code
     */
    public static PracticalAuthoringEligibilityException courseGitNotConfigured() {
        return new PracticalAuthoringEligibilityException(HttpStatus.UNPROCESSABLE_ENTITY, COURSE_GIT_NOT_CONFIGURED,
                "The course must link a Git organization before creating or opening a practical challenge.", null);
    }

    /** Creates the sanitized dependency failure.
     * @param cause downstream or transport failure, or null
     * @return 503 error with the stable eligibility code
     */
    public static PracticalAuthoringEligibilityException unavailable(Throwable cause) {
        return new PracticalAuthoringEligibilityException(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE_CODE,
                "Practical authoring eligibility could not be verified.", cause);
    }

    /** @return public HTTP status */
    public HttpStatus getStatus() {
        return status;
    }

    /** @return stable machine-readable code */
    public String getCode() {
        return code;
    }
}
