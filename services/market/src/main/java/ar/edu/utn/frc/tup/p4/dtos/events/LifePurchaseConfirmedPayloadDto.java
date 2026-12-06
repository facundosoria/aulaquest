package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.Objects;

/**
 * Domain payload of the {@code LIFE_PURCHASE_CONFIRMED} event (US-5899).
 * Wrapped by {@link EventEnvelope}. Implements {@link OrderScopedPayload}
 * so that {@code OutboxOrderEventPublisher} can extract the internal order
 * id as the outbox row's {@code aggregate_id}.
 *
 * <p>{@code orderId} is the order's external identifier (US-6268 T03): the
 * same canonical UUID, at most 36 characters, sent as {@code orderId} in the
 * order's {@code HOLD_CREATE_REQUESTED}, so Accounting links this credit to
 * the order's {@code DIRECT_PURCHASE_DEBIT}. {@code courseId} is the same
 * cohort the hold was requested for. {@code aggregateOrderId} never reaches
 * the wire.</p>
 *
 * @param studentId student identifier
 * @param courseId course cohort identifier, the same one used by the hold
 * @param orderId external order identifier, the same one used by the hold
 * @param quantity number of lives purchased, strictly greater than or equal to 1
 * @param aggregateOrderId internal persisted order identifier, not serialized
 */
@JsonPropertyOrder({"student_id", "course_id", "order_id", "quantity"})
public record LifePurchaseConfirmedPayloadDto(
        @JsonProperty("student_id")
        String studentId,
        @JsonProperty("course_id")
        String courseId,
        @JsonProperty("order_id")
        String orderId,
        @JsonProperty("quantity")
        Integer quantity,
        @JsonIgnore Long aggregateOrderId
) implements OrderScopedPayload {

    /**
     * Minimum valid purchase quantity for lives.
     */
    private static final int MIN_QUANTITY = 1;

    /**
     * Canonical constructor validating that all fields are mandatory, the
     * three identifiers non-blank and at most 36 characters (Accounting's
     * limit) and {@code quantity} an integer >= 1.
     *
     * @throws NullPointerException if any argument is null
     * @throws IllegalArgumentException if any identifier is blank or longer
     *         than 36 characters, or quantity is less than 1
     */
    public LifePurchaseConfirmedPayloadDto {
        ExternalId.require("studentId", studentId);
        ExternalId.require("courseId", courseId);
        ExternalId.requireOrderId(orderId);
        Objects.requireNonNull(quantity, "quantity must not be null");
        if (quantity < MIN_QUANTITY) {
            throw new IllegalArgumentException("quantity must be greater than or equal to 1");
        }
        Objects.requireNonNull(aggregateOrderId, "aggregateOrderId must not be null");
    }
}
