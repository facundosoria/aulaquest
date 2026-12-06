package ar.edu.utn.frc.tup.p4.dtos.accounting;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Payload of {@code PURCHASE_REFUND_REJECTED} (tpi-accounting#467): nothing
 * was written, the hold stays {@code COMMITTED} and the debit in place. Every
 * reason is definitive ({@code HOLD_NOT_FOUND}, {@code HOLD_NOT_COMMITTED},
 * {@code HOLD_NOT_REFUNDABLE}, {@code ORDER_HOLD_MISMATCH},
 * {@code AMOUNT_MISMATCH}, {@code INVALID_AMOUNT}, {@code INVALID_REASON},
 * {@code INVALID_LLM_ORDER_STATUS}, {@code ACCOUNT_NOT_FOUND},
 * {@code ACCOUNT_INACTIVE}), so Mercado reviews the order instead of retrying.
 *
 * @param correlationId {@code event_id} of the {@code
 *        PURCHASE_REFUND_REQUESTED}
 * @param orderId {@code order_id} of the hold
 * @param holdId the hold
 * @param reason rejection reason
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PurchaseRefundRejectedPayloadDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("reason") String reason) {
}
