package ar.edu.utn.frc.tup.p4.dtos.bank;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Command Mercado sends to Accounting to increase a previously granted hold
 * (US-9472 T02; {@code HOLD_INCREASE_REQUESTED}). Carries the hold's new
 * total, not the difference. Carries no {@code correlation_id}: the answer
 * correlates through the envelope's {@code eventId}, like the create
 * command (KD4).
 *
 * @param holdId Accounting-issued identifier of the hold to increase
 * @param newTotalAmount new total of coins to hold, greater than 0
 */
public record BankHoldIncreaseRequestDto(
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("new_total_amount") BigDecimal newTotalAmount) {

    /**
     * Compact constructor validating the hold and the new total.
     *
     * @throws NullPointerException if {@code holdId} or
     *         {@code newTotalAmount} is null
     * @throws IllegalArgumentException if {@code holdId} is blank or
     *         {@code newTotalAmount} is not greater than 0
     */
    public BankHoldIncreaseRequestDto {
        Objects.requireNonNull(holdId, "holdId must not be null");
        if (holdId.isBlank()) {
            throw new IllegalArgumentException("holdId must not be blank");
        }
        Objects.requireNonNull(newTotalAmount, "newTotalAmount must not be null");
        if (newTotalAmount.signum() <= 0) {
            throw new IllegalArgumentException("newTotalAmount must be greater than 0");
        }
    }
}
