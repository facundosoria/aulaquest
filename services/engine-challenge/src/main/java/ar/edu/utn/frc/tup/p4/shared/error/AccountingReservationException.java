package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Failed or unusable Accounting reservation that the student cannot fix. */
public class AccountingReservationException extends AttemptBusinessException {
    private static final long serialVersionUID = 1L;

    /** Creates a reservation failure with a stable API status and code.
     * @param code stable machine-readable error code
     * @param status public HTTP status
     * @param detail diagnostic detail, never sent to the client
     */
    public AccountingReservationException(String code, HttpStatus status, String detail) {
        super(code, status, detail);
    }

    /** Creates a reservation failure preserving its cause.
     * @param code stable machine-readable error code
     * @param status public HTTP status
     * @param detail diagnostic detail, never sent to the client
     * @param cause downstream or transport failure
     */
    public AccountingReservationException(String code, HttpStatus status, String detail, Throwable cause) {
        super(code, status, detail, cause);
    }
}
