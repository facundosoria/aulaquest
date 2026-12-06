package ar.edu.utn.frc.tup.p4.dtos.bank;

import java.math.BigDecimal;

/**
 * Outcome of a hold increase command (US-9472 T02), applied through
 * {@code GoalHoldEventHandler}. Mirrors {@link BankHoldResultDto}: never
 * serialized on the wire.
 */
public sealed interface BankHoldIncreaseResultDto {

    /**
     * Accounting answered {@code HOLD_INCREASED}.
     *
     * @param holdId identifier of the increased hold
     * @param totalAmount the hold's new total
     */
    record Increased(String holdId, BigDecimal totalAmount) implements BankHoldIncreaseResultDto {
    }

    /**
     * Accounting answered the increase with {@code HOLD_REJECTED}.
     *
     * @param reason raw Accounting rejection code
     * @param message raw rejection detail
     */
    record Rejected(String reason, String message) implements BankHoldIncreaseResultDto {
    }
}
