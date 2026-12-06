package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Accounting cannot safely attribute a legacy reservation to a generation. */
public final class AccountingReconciliationRequiredException extends AccountingReservationException {
    private static final long serialVersionUID = 1L;
    /** Wire reason returned by Accounting. */
    public static final String REASON = "RESERVATION_RECONCILIATION_REQUIRED";

    /** @param cause Accounting's refusal */
    public AccountingReconciliationRequiredException(Throwable cause) {
        super("ACCOUNTING_RESERVATION_RECONCILIATION_REQUIRED", HttpStatus.SERVICE_UNAVAILABLE,
                "Accounting requires reconciliation of the reservation", cause);
    }
}
