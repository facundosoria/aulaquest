package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Copy-to-cohort request rejected before or while duplicating the origin. */
public class ChallengeCopyException extends AttemptBusinessException {
    private static final long serialVersionUID = 1L;

    /** Creates a refused copy request with a safe HTTP response.
     * @param code stable error code
     * @param status HTTP response status
     * @param detail safe error description
     */
    public ChallengeCopyException(String code, HttpStatus status, String detail) {
        super(code, status, detail);
    }

    /** Creates a refused copy request preserving the original failure.
     * @param code stable error code
     * @param status HTTP response status
     * @param detail safe error description
     * @param cause failure that triggered this error
     */
    public ChallengeCopyException(String code, HttpStatus status, String detail, Throwable cause) {
        super(code, status, detail, cause);
    }
}
