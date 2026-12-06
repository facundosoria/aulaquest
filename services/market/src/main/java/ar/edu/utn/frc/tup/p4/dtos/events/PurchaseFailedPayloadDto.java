package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.PurchaseFailureReason;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;

/**
 * Domain payload of the {@code PURCHASE_FAILED} notice (US-1051 T02,
 * purchase notice contract version 1): the purchase did not complete and
 * nothing was charged. Wrapped by {@link EventEnvelope}. Implements
 * {@link OrderScopedPayload} so {@code OutboxOrderEventPublisher} can fill
 * the outbox row's {@code aggregate_id}; {@code aggregateOrderId} never
 * reaches the wire. It carries no price.
 *
 * @param orderId external order reference ({@code orderRef})
 * @param studentId student who tried to buy, the only recipient
 * @param courseId course cohort the purchase was tried in
 * @param offerId catalog offer, as a string on the wire
 * @param offerName offer name at purchase time
 * @param itemType item type of the offer
 * @param quantity units tried: the lives granted for a life, 1 otherwise
 * @param reason normalized failure reason
 * @param failedAt instant the order reached its final state
 * @param aggregateOrderId internal persisted order identifier, not serialized
 */
@JsonPropertyOrder({"order_id", "student_id", "course_id", "offer_id", "offer_name", "item_type", "quantity",
        "reason", "failed_at"})
public record PurchaseFailedPayloadDto(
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
        @JsonProperty("reason")
        PurchaseFailureReason reason,
        @JsonProperty("failed_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant failedAt,
        @JsonIgnore Long aggregateOrderId
) implements OrderScopedPayload {
}
