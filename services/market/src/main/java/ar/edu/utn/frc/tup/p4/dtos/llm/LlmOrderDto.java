package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Order response in LLM credit market
 * (contract {@code b8-candidate-1} §4.3 - §4.6).
 *
 * @param contractVersion technical contract version
 * @param orderId external order reference
 * @param reservationId opaque reservation identifier
 * @param capacityPoolId opaque capacity pool identifier
 * @param organizationId organization identifier
 * @param cohortId course cohort identifier
 * @param studentId student user identifier
 * @param creditsQuantity quantity of credits in package
 * @param reservationStatus status of reservation
 * @param deliveryStatus status of delivery
 * @param rejectionCode rejection reason code when rejected
 * @param version optimistic locking version
 * @param delivery delivery details if delivered
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmOrderDto(
        @JsonProperty("contract_version") String contractVersion,
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("reservation_id") UUID reservationId,
        @JsonProperty("capacity_pool_id") UUID capacityPoolId,
        @JsonProperty("organization_id") UUID organizationId,
        @JsonProperty("cohort_id") String cohortId,
        @JsonProperty("student_id") UUID studentId,
        @JsonProperty("credits_quantity") Integer creditsQuantity,
        @JsonProperty("reservation_status") String reservationStatus,
        @JsonProperty("delivery_status") String deliveryStatus,
        @JsonProperty("rejection_code") String rejectionCode,
        @JsonProperty("version") Long version,
        @JsonProperty("delivery") LlmDeliveryBlockDto delivery
) {
}
