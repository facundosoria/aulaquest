package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Request body for linking a capacity pool (contract {@code b8-candidate-1} §4.1).
 *
 * @param organizationId organization identifier
 * @param cohortId course cohort identifier
 * @param offerId offer reference, a decimal id ({@code "42"})
 * @param creditsQuantity credits package quantity (multiple of 10)
 */
public record LlmLinkPoolRequestDto(
        @JsonProperty("organization_id") UUID organizationId,
        @JsonProperty("cohort_id") String cohortId,
        @JsonProperty("offer_id") String offerId,
        @JsonProperty("credits_quantity") int creditsQuantity
) {
}
