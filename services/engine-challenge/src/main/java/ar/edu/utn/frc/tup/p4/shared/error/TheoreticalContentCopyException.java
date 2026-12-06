package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Theoretical content copy rejected or unreachable through the Gateway. */
public class TheoreticalContentCopyException extends AttemptBusinessException {
    private static final long serialVersionUID = 1L;

    /** Creates a copy failure with a stable API status and code.
     * @param code stable machine-readable error code
     * @param status public HTTP status
     * @param detail safe client-facing detail
     */
    public TheoreticalContentCopyException(String code, HttpStatus status, String detail) {
        super(code, status, detail);
    }

    /** Creates a copy failure preserving its cause.
     * @param code stable machine-readable error code
     * @param status public HTTP status
     * @param detail safe client-facing detail
     * @param cause downstream or transport failure
     */
    public TheoreticalContentCopyException(String code, HttpStatus status, String detail, Throwable cause) {
        super(code, status, detail, cause);
    }
}
