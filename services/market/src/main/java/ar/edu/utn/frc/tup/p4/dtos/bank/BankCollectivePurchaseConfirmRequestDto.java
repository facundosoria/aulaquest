package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Command Mercado sends to Accounting to confirm the batch debit for a
 * collective goal (DEC-029, Q-026 #2, US-9475 T03;
 * {@code COLLECTIVE_PURCHASE_CONFIRM_REQUESTED}).
 *
 * @param orderId the canonical {@code goal_ref} UUID string
 * @param courseId course identifier of the goal
 * @param expectedHoldIds list of Accounting hold IDs to debit atomically
 * @param expectedTotalAmount total sum expected to be debited
 * @param settlement settlement type ({@code GOAL_REACHED} or
 *                   {@code GOAL_FORFEITED})
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BankCollectivePurchaseConfirmRequestDto(
        @JsonProperty("order_id") String orderId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("expected_hold_ids") List<String> expectedHoldIds,
        @JsonProperty("expected_total_amount") BigDecimal expectedTotalAmount,
        @JsonProperty("settlement") GoalSettlementType settlement) {

    /**
     * Compact constructor validating required fields.
     */
    public BankCollectivePurchaseConfirmRequestDto {
        ExternalId.requireOrderId(orderId);
        ExternalId.require("courseId", courseId);
        Objects.requireNonNull(expectedHoldIds, "expectedHoldIds must not be null");
        Objects.requireNonNull(expectedTotalAmount, "expectedTotalAmount must not be null");
        Objects.requireNonNull(settlement, "settlement must not be null");
    }
}
