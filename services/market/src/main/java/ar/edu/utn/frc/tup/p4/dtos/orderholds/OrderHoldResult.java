package ar.edu.utn.frc.tup.p4.dtos.orderholds;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Result of a synchronous order hold operation (create or confirm)
 * against Accounting.
 * Sealed to the three business outcomes:
 * <ul>
 *   <li>Granted / Confirmed: hold granted or confirmed with hold ID,
 *       expiration, and amount.</li>
 *   <li>Rejected: recognized business rejection with reason code and
 *       message.</li>
 *   <li>Unknown: timeout, connection error, or 5xx where the caller cannot
 *       tell whether Accounting applied it.</li>
 * </ul>
 */
public sealed interface OrderHoldResult {

    /**
     * The hold was successfully granted in Accounting.
     *
     * @param holdId identifier of the granted hold
     * @param expiresAt instant the hold will expire if not confirmed
     * @param amount coins held
     */
    record Granted(UUID holdId, Instant expiresAt, BigDecimal amount) implements OrderHoldResult {
    }

    /**
     * The hold was successfully confirmed in Accounting.
     *
     * @param holdId identifier of the confirmed hold
     * @param expiresAt hold expiration instant if provided, or {@code null}
     * @param amount coins debited
     */
    record Confirmed(UUID holdId, Instant expiresAt, BigDecimal amount) implements OrderHoldResult {

        /**
         * Convenience constructor for confirmations where expiration is omitted.
         *
         * @param confirmedHoldId identifier of the confirmed hold
         * @param confirmedAmount coins debited
         */
        public Confirmed(UUID confirmedHoldId, BigDecimal confirmedAmount) {
            this(confirmedHoldId, null, confirmedAmount);
        }
    }

    /**
     * Accounting returned a recognized business rejection (400, 404, 409, 422).
     * Never thrown as an exception.
     *
     * @param reason machine rejection code (e.g. {@code INSUFFICIENT_BALANCE})
     * @param message descriptive rejection message
     */
    record Rejected(String reason, String message) implements OrderHoldResult {
    }

    /**
     * Accounting could not be reached, timed out, or answered a 5xx:
     * the caller cannot determine whether Accounting applied the operation.
     *
     * @param message failure detail
     * @param cause underlying cause exception, or {@code null}
     */
    record Unknown(String message, Throwable cause) implements OrderHoldResult {

        /**
         * Convenience constructor without an explicit cause.
         *
         * @param failureMessage failure detail
         */
        public Unknown(String failureMessage) {
            this(failureMessage, null);
        }
    }
}
