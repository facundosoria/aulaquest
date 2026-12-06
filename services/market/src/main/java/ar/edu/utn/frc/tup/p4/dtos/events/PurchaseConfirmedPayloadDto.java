package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;

/**
 * Domain payload of the {@code PURCHASE_CONFIRMED} notice (US-138 T05;
 * reshaped to the purchase notice contract version 1 by US-1051 T02).
 * Wrapped by {@link EventEnvelope}. Implements {@link OrderScopedPayload}
 * so {@code OutboxOrderEventPublisher} can fill the outbox row's
 * {@code aggregate_id}; {@code aggregateOrderId} never reaches the wire.
 *
 * @param orderId external order reference ({@code orderRef}), the same
 *                {@code orderId} Mercado uses with Accounting on the bus
 * @param studentId student who bought, the only recipient of the notice
 * @param courseId course cohort the purchase was made in
 * @param offerId purchased catalog offer, as a string on the wire
 * @param offerName offer name at purchase time
 * @param itemType item type of the offer
 * @param quantity units bought: the lives granted for a life, 1 otherwise
 * @param amount coins charged: the order's applied price
 * @param holdId Accounting hold that was confirmed, for traceability
 * @param confirmedAt instant the order became {@code CONFIRMED}
 * @param aggregateOrderId internal persisted order identifier, not serialized
 */
@JsonPropertyOrder({"order_id", "student_id", "course_id", "offer_id", "offer_name", "item_type", "quantity",
        "amount", "hold_id", "confirmed_at"})
public record PurchaseConfirmedPayloadDto(
        @JsonProperty("order_id")
        String orderId,
        @JsonProperty("student_id")
        String studentId,
        @JsonProperty("course_id")
        String courseId,
        @JsonProperty("offer_id")
        String offerId,
        @JsonProperty("offer_name")
        String offerName,
        @JsonProperty("item_type")
        ItemType itemType,
        @JsonProperty("quantity")
        Integer quantity,
        @JsonProperty("amount")
        Integer amount,
        @JsonProperty("hold_id")
        String holdId,
        @JsonProperty("confirmed_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant confirmedAt,
        @JsonIgnore Long aggregateOrderId
) implements OrderScopedPayload {
}
