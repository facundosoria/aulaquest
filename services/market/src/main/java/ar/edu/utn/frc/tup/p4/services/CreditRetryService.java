package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;

/**
 * Resends an order's credit command after Accounting answers
 * {@code TECHNICAL_FAILURE} (tpi-market#427). That answer is transient:
 * Accounting credited nothing, so Mercado resends the same payload with a
 * new {@code event_id} on the configured waits, and gives the order its
 * final outcome only when the resends are exhausted.
 */
public interface CreditRetryService {

    /**
     * Schedules the next resend of the order's credit command, inside the
     * caller's transaction. The caller has already checked that the order
     * still waits for this credit.
     *
     * @param order the order whose credit command failed
     * @param kind credit command to resend
     * @return {@code true} when a resend is pending and the caller must leave
     *     the order as it is; {@code false} when the resends are exhausted and
     *     the caller applies the final outcome
     */
    boolean scheduleResend(OrderEntity order, CreditRetryKind kind);

    /**
     * Writes the resends that are due, each in its own transaction, so one
     * failure never stops the rest. Invoked by the resend job.
     */
    void resendDue();
}
