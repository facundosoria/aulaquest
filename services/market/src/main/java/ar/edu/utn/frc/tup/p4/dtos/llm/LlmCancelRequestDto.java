package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Request body for cancelling a credit reservation
 * (contract {@code b8-candidate-1} §4.6).
 *
 * @param organizationId organization identifier
 * @param cohortId course cohort identifier
 * @param reservationId reservation identifier
 * @param holdId coin hold identifier from Accounting (optional)
 */
public record LlmCancelRequestDto(
        @JsonProperty("organization_id") UUID organizationId,
        @JsonProperty("cohort_id") String cohortId,
        @JsonProperty("reservation_id") UUID reservationId,
        @JsonProperty("hold_id") String holdId
) {
}
