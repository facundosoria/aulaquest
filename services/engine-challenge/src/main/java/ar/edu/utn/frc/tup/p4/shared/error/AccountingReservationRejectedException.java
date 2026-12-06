package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Accounting refused the reservation of an attempt for a business reason. */
public class AccountingReservationRejectedException extends AttemptBusinessException {
    private static final long serialVersionUID = 1L;

    /** Raw refusal code returned by Accounting. */
    private final String reason;

    /** Creates the refusal with the reason reported by Accounting.
     * @param rejectionReason Accounting code, e.g. {@code INSUFFICIENT_LIVES}
     * @param cause Accounting response that carried the refusal
     */
    public AccountingReservationRejectedException(String rejectionReason, Throwable cause) {
        super("ACCOUNTING_RESERVATION_REJECTED", HttpStatus.CONFLICT,
                "Accounting rejected the reservation: " + rejectionReason, cause);
        reason = rejectionReason;
    }

    /** Returns the Accounting refusal code without restricting its vocabulary.
     * @return raw reason
     */
    public String getReason() {
        return reason;
    }
}
