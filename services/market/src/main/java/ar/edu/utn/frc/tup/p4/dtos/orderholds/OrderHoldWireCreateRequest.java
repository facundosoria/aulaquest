package ar.edu.utn.frc.tup.p4.dtos.orderholds;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Wire request body for
 * {@code POST /api/accounting/courses/{courseId}/coin-holds}.
 *
 * @param requestId idempotency key
 * @param studentId student identifier
 * @param orderId order identifier
 * @param orderType order type, must be {@code DIRECT_PURCHASE}
 * @param amount positive integer/decimal coin amount
 * @param offerId optional catalog offer identifier
 * @param creditsQuantity optional AI credits quantity
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderHoldWireCreateRequest(
        @JsonProperty("request_id") UUID requestId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("order_type") String orderType,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("offer_id") String offerId,
        @JsonProperty("credits_quantity") Integer creditsQuantity
) {
}
