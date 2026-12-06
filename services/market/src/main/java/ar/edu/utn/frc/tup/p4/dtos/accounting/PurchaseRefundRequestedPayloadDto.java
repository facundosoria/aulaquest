package ar.edu.utn.frc.tup.p4.dtos.accounting;

import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payload of {@code PURCHASE_REFUND_REQUESTED} on {@code accounting.events}
 * (tpi-accounting#467, AsyncAPI 2.29.0): Mercado asks Accounting to give back
 * the coins of an AI credits order it charged and LLM closed without
 * delivering (tpi-market#375). Answered with {@code PURCHASE_REFUNDED} or
 * {@code PURCHASE_REFUND_REJECTED}, whose {@code correlation_id} is this
 * command's {@code event_id}.
 *
 * <p>Validated here with Accounting's own rules, so a command it would answer
 * with {@code INVALID_*} or send to its DLT is never written.</p>
 *
 * @param orderId {@code order_id} of the charged hold, a canonical UUID
 * @param studentId charged student, at most 36 characters
 * @param courseId cohort of the charge, at most 36 characters
 * @param holdId the {@code COMMITTED} hold, a canonical UUID
 * @param amount coins charged, positive with at most two decimals
 * @param reason short reason stored in the ledger entry, 1 to 100 characters
 * @param llmOrderStatus optional terminal state LLM reported, 1 to 64
 *        characters
 */
@JsonPropertyOrder({"order_id", "student_id", "course_id", "hold_id", "amount", "reason", "llm_order_status"})
public record PurchaseRefundRequestedPayloadDto(
        @JsonProperty("order_id") String orderId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("reason") String reason,
        @JsonProperty("llm_order_status") @JsonInclude(JsonInclude.Include.NON_NULL) String llmOrderStatus) {

    /** Longest {@code reason} Accounting stores without truncating. */
    public static final int REASON_MAX_LENGTH = 100;

    /** Longest {@code llm_order_status} Accounting accepts. */
    public static final int LLM_ORDER_STATUS_MAX_LENGTH = 64;

    /** Largest number of decimals of a coin amount. */
    public static final int AMOUNT_MAX_SCALE = 2;

    /**
     * Validates the command.
     *
     * @throws IllegalArgumentException if a field breaks Accounting's rules
     */
    public PurchaseRefundRequestedPayloadDto {
        requireCanonicalUuid("orderId", orderId);
        ExternalId.require("studentId", studentId);
        ExternalId.require("courseId", courseId);
        requireCanonicalUuid("holdId", holdId);
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > AMOUNT_MAX_SCALE) {
            throw new IllegalArgumentException("amount must be positive with at most two decimals");
        }
        if (reason == null || reason.isBlank() || reason.length() > REASON_MAX_LENGTH) {
            throw new IllegalArgumentException("reason must have 1 to " + REASON_MAX_LENGTH + " characters");
        }
        if (llmOrderStatus != null
                && (llmOrderStatus.isBlank() || llmOrderStatus.length() > LLM_ORDER_STATUS_MAX_LENGTH)) {
            throw new IllegalArgumentException(
                    "llmOrderStatus must have 1 to " + LLM_ORDER_STATUS_MAX_LENGTH + " characters when present");
        }
    }

    /**
     * Requires a canonical (lower-case, hyphenated) UUID.
     *
     * @param field field name, for the message
     * @param value value to check
     * @throws IllegalArgumentException if the value is not a canonical UUID
     */
    private static void requireCanonicalUuid(String field, String value) {
        if (!isCanonicalUuid(value)) {
            throw new IllegalArgumentException(field + " must be a canonical UUID");
        }
    }

    /**
     * Tells whether a value is a canonical UUID.
     *
     * @param value value to check
     * @return {@code true} for a canonical UUID
     */
    public static boolean isCanonicalUuid(String value) {
        if (value == null) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
