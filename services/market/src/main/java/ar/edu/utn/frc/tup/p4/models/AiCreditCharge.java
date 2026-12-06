package ar.edu.utn.frc.tup.p4.models;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What Accounting charged for an AI credit order, kept so a refund can be
 * requested later with the exact hold {@code order_id} and debit
 * (tpi-market#375).
 *
 * @param holdOrderId Accounting {@code order_id} of the charged hold
 * @param amount coins debited, positive
 */
public record AiCreditCharge(String holdOrderId, BigDecimal amount) {

    /**
     * Validates the charge.
     *
     * @throws IllegalArgumentException if the order id is blank or the amount
     *        is not positive
     */
    public AiCreditCharge {
        if (holdOrderId == null || holdOrderId.isBlank()) {
            throw new IllegalArgumentException("holdOrderId must not be blank");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
    }

    /**
     * Builds the charge of an auction bid, or nothing when a part is
     * missing: the delivery is scheduled anyway, and a refund of that order
     * is then refused by Mercado instead of sent with wrong data.
     *
     * @param holdOrderId Accounting {@code order_id} of the bid hold
     * @param amount confirmed bid total
     * @return the charge, or {@code null} when it cannot be built
     */
    public static AiCreditCharge of(UUID holdOrderId, BigDecimal amount) {
        if (holdOrderId == null || amount == null || amount.signum() <= 0) {
            return null;
        }
        return new AiCreditCharge(holdOrderId.toString(), amount);
    }
}
