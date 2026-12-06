package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.Objects;

/**
 * Domain payload of the {@code CHEST_XP_CREDIT} event (DEC-033, contract
 * confirmed by Roadmap for its {@code MARKET_CHEST} XP source): Market asks
 * Roadmap to credit the XP a chest order drew, once the chest price was
 * debited, without waiting for an answer. Roadmap stores it as is, with no
 * multiplier, and deduplicates it by {@code eventId} and {@code orderId}.
 * Wrapped by
 * {@link EventEnvelope}; {@link OrderScopedPayload} gives the outbox row its
 * {@code aggregate_id}.
 *
 * <p>{@code orderId} is the external id of the hold and {@code courseId} the
 * cohort of the order, where the XP goes. Roadmap parses the student and the
 * cohort as UUIDs and sends anything else to its DLT, so both must be
 * UUIDs. {@code aggregateOrderId} never reaches the wire.</p>
 *
 * @param studentId student identifier, a UUID
 * @param courseId course cohort identifier, a UUID, the same one used by the
 *        hold
 * @param orderId external order identifier, the same one used by the hold
 * @param amount XP to credit, from 1 to {@link ChestLimits#MAX_XP_PRIZE}
 * @param aggregateOrderId internal persisted order identifier, not serialized
 */
@JsonPropertyOrder({"student_id", "course_id", "order_id", "amount"})
public record ChestXpCreditPayloadDto(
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
     * Canonical constructor validating that all fields are mandatory,
     * {@code studentId} and {@code courseId} canonical UUIDs, {@code orderId}
     * non-blank and at most 36 characters, and {@code amount} within the XP
     * prize range.
     *
     * @throws NullPointerException if any argument is null
     * @throws IllegalArgumentException if the student or the cohort is not a
     *         UUID, the order id is blank or longer than 36 characters, or the
     *         amount is out of range
     */
    public ChestXpCreditPayloadDto {
        ExternalId.requireUuid("studentId", studentId);
        ExternalId.requireUuid("courseId", courseId);
        ExternalId.requireOrderId(orderId);
        Objects.requireNonNull(amount, "amount must not be null");
        if (amount < 1 || amount > ChestLimits.MAX_XP_PRIZE) {
            throw new IllegalArgumentException("amount must be between 1 and " + ChestLimits.MAX_XP_PRIZE);
        }
        Objects.requireNonNull(aggregateOrderId, "aggregateOrderId must not be null");
    }
}
