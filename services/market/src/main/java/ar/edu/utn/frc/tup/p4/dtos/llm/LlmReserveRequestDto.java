package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Request body for reserving credits in LLM service
 * (contract {@code b8-candidate-1} §4.3).
 *
 * @param organizationId organization identifier
 * @param cohortId course cohort identifier
 * @param offerId offer reference, a decimal id ({@code "42"})
 * @param capacityPoolId capacity pool identifier
 * @param studentId student user identifier
 * @param creditsQuantity credits package quantity (multiple of 10)
 */
public record LlmReserveRequestDto(
        @JsonProperty("organization_id") UUID organizationId,
        @JsonProperty("cohort_id") String cohortId,
        @JsonProperty("offer_id") String offerId,
        @JsonProperty("capacity_pool_id") UUID capacityPoolId,
        @JsonProperty("student_id") UUID studentId,
        @JsonProperty("credits_quantity") int creditsQuantity
) {
}
