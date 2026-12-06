package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Command Mercado sends to Banco to request a coin hold (US-138 T07, D1/D3;
 * {@code HOLD_CREATE_REQUESTED}). Carries no {@code currency} (implicit) and
 * no {@code commandId}: correlation uses the envelope's {@code eventId}
 * (KD4), resolved back to the aggregate through the outbox row (D5).
 *
 * @param orderId external order identifier: the canonical {@code orderRef}
 *                UUID, at most 36 characters (US-6268 T03), the same one
 *                later sent in {@code LIFE_PURCHASE_CONFIRMED}
 * @param studentId identifier of the student whose coins are held
 * @param courseId course cohort identifier the order belongs to
 * @param orderType Banco order-type wire string (Q1;
 *                  {@code "DIRECT_PURCHASE"} for direct-purchase orders)
 * @param amount the coins to hold, the order's {@code appliedPrice}
 * @param ttlSeconds hold lifetime in seconds, omitted from the wire when
 *                   {@code null}; always {@code null} for a direct purchase,
 *                   whose TTL Accounting owns (US-9472 T01)
 * @param offerId AI credits holds only (B8): persisted decimal offer id,
 *                stored opaquely by Accounting (tpi-accounting#436)
 * @param creditsQuantity AI credits holds only, with {@code offerId}
 */
public record BankHoldRequestDto(
        @JsonProperty("order_id") String orderId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("order_type") String orderType,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("ttl_seconds") @JsonInclude(JsonInclude.Include.NON_NULL) Long ttlSeconds,
        @JsonProperty("offer_id") @JsonInclude(JsonInclude.Include.NON_NULL) String offerId,
        @JsonProperty("credits_quantity") @JsonInclude(JsonInclude.Include.NON_NULL) Integer creditsQuantity) {

    /**
     * Maximum length of {@code offer_id}, the Accounting column size
     * (tpi-accounting#436).
     */
    public static final int OFFER_ID_MAX_LENGTH = 64;

    /**
     * Compact constructor validating the identifiers Accounting limits to 36
     * characters (US-6268 T03).
     *
     * @throws NullPointerException if an identifier is null
     * @throws IllegalArgumentException if an identifier is blank or longer
     *         than 36 characters, or the purchase reference is incomplete or
     *         invalid
     */
    public BankHoldRequestDto {
        ExternalId.requireOrderId(orderId);
        ExternalId.require("studentId", studentId);
        ExternalId.require("courseId", courseId);
        requirePurchaseReference(offerId, creditsQuantity);
    }

    /**
     * Builds a hold without purchase reference (every hold but an AI credits
     * one), byte-identical on the wire to the pre-B8 command.
     *
     * @param externalOrderId external order identifier
     * @param holder identifier of the student whose coins are held
     * @param cohort course cohort identifier
     * @param type Banco order-type wire string
     * @param coins the coins to hold
     * @param ttl hold lifetime in seconds, or {@code null}
     */
    public BankHoldRequestDto(String externalOrderId, String holder, String cohort, String type,
                              BigDecimal coins, Long ttl) {
        this(externalOrderId, holder, cohort, type, coins, ttl, null, null);
    }

    /**
     * Validates the optional purchase reference: both absent, or both present
     * with a non-blank {@code offerId} of at most 64 characters and a
     * positive {@code creditsQuantity}.
     *
     * @param offerId purchase reference offer id
     * @param creditsQuantity purchase reference credits
     */
    private static void requirePurchaseReference(String offerId, Integer creditsQuantity) {
        if (offerId == null && creditsQuantity == null) {
            return;
        }
        if (offerId == null || creditsQuantity == null) {
            throw new IllegalArgumentException("offerId and creditsQuantity must be both present or both absent");
        }
        if (offerId.isBlank() || offerId.length() > OFFER_ID_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "offerId must be non-blank and at most " + OFFER_ID_MAX_LENGTH + " characters");
        }
        if (creditsQuantity <= 0) {
            throw new IllegalArgumentException("creditsQuantity must be positive");
        }
    }
}
