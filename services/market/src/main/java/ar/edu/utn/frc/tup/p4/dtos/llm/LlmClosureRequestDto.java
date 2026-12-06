package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Request body for requesting capacity pool closure
 * (contract {@code b8-candidate-1} §4.7).
 *
 * @param organizationId organization identifier
 * @param cohortId course cohort identifier
 */
public record LlmClosureRequestDto(
        @JsonProperty("organization_id") UUID organizationId,
        @JsonProperty("cohort_id") String cohortId
) {
}
