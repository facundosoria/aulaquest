package ar.edu.utn.frc.tup.p4.dtos.accounting;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Payload of {@code PURCHASE_REFUNDED} (tpi-accounting#467): the coins of the
 * order are back, as a new {@code COINS_REVERSAL} entry. The hold stays
 * {@code COMMITTED}. Also the answer to a repeated request of an order already
 * refunded, with the same entries.
 *
 * @param correlationId {@code event_id} of the {@code
 *        PURCHASE_REFUND_REQUESTED}
 * @param orderId {@code order_id} of the refunded hold
 * @param holdId refunded hold
 * @param studentId refunded student
 * @param courseId cohort of the refund
 * @param amount coins given back
 * @param reversalEntryId {@code COINS_REVERSAL} entry
 * @param originalEntryId debit entry the refund reversed
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PurchaseRefundedPayloadDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("reversal_entry_id") String reversalEntryId,
        @JsonProperty("original_entry_id") String originalEntryId) {
}
