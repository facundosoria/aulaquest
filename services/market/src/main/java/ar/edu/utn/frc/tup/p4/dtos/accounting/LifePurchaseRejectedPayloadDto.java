package ar.edu.utn.frc.tup.p4.dtos.accounting;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Payload of {@code LIFE_PURCHASE_REJECTED}, published by Accounting on
 * {@code accounting.events} when it cannot credit the lives of a
 * {@code LIFE_PURCHASE_CONFIRMED} (US-6268 T04). Accounting credits nothing;
 * the coins stay debited. A {@code TECHNICAL_FAILURE} is transient and
 * Mercado resends the confirmation (tpi-market#427).
 *
 * @param orderId external order identifier, the order's {@code orderRef}
 * @param studentId student of the rejected credit
 * @param courseId course cohort of the rejected credit
 * @param quantity lives that were not credited
 * @param reason {@code ACCOUNT_NOT_FOUND}, {@code ACCOUNT_INACTIVE} or
 *     {@code TECHNICAL_FAILURE}
 * @param message human-readable detail from Accounting
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LifePurchaseRejectedPayloadDto(
        @JsonProperty("order_id") String orderId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        Integer quantity,
        String reason,
        String message) {
}
