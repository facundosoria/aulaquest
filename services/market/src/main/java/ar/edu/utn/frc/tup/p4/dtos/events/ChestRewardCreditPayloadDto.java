package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.Objects;

/**
 * Domain payload of the {@code CHEST_REWARD_CREDIT} event (DEC-034, name and
 * shape provisional until Accounting implements the credit): Market asks
 * Accounting to credit the coins a chest order drew, once the chest price was
 * debited, without waiting for an answer. Wrapped by {@link EventEnvelope}.
 * Implements {@link OrderScopedPayload} so that
 * {@code OutboxOrderEventPublisher} can extract the internal order id as the
 * outbox row's {@code aggregate_id}.
 *
 * <p>{@code orderId} is the order's external identifier, the same one sent in
 * its {@code HOLD_CREATE_REQUESTED}, so Accounting links this credit to the
 * order's {@code DIRECT_PURCHASE_DEBIT} and deduplicates it per account and
 * order. {@code courseId} is the cohort the hold was requested for.
 * {@code aggregateOrderId} never reaches the wire.</p>
 *
 * @param studentId student identifier
 * @param courseId course cohort identifier, the same one used by the hold
 * @param orderId external order identifier, the same one used by the hold
 * @param amount coins to credit, from 1 to {@link ChestLimits#MAX_COIN_PRIZE}
 * @param aggregateOrderId internal persisted order identifier, not serialized
 */
@JsonPropertyOrder({"student_id", "course_id", "order_id", "amount"})
public record ChestRewardCreditPayloadDto(
        @JsonProperty("student_id")
        String studentId,
        @JsonProperty("course_id")
        String courseId,
        @JsonProperty("order_id")
        String orderId,
        @JsonProperty("amount")
        Integer amount,
        @JsonIgnore Long aggregateOrderId
) implements OrderScopedPayload {

    /**
     * Canonical constructor validating that all fields are mandatory, the
     * three identifiers non-blank and at most 36 characters (Accounting's
     * limit) and {@code amount} within the coins prize range.
     *
     * @throws NullPointerException if any argument is null
     * @throws IllegalArgumentException if any identifier is blank or longer
     *         than 36 characters, or the amount is out of range
     */
    public ChestRewardCreditPayloadDto {
        ExternalId.require("studentId", studentId);
        ExternalId.require("courseId", courseId);
        ExternalId.requireOrderId(orderId);
        Objects.requireNonNull(amount, "amount must not be null");
        if (amount < 1 || amount > ChestLimits.MAX_COIN_PRIZE) {
            throw new IllegalArgumentException("amount must be between 1 and " + ChestLimits.MAX_COIN_PRIZE);
        }
        Objects.requireNonNull(aggregateOrderId, "aggregateOrderId must not be null");
    }
}
