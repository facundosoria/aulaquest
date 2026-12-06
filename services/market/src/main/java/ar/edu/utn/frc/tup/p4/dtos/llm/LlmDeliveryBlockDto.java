package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Delivery block in an order response (contract {@code b8-candidate-1} §6).
 *
 * @param creditsDelivered total credits delivered
 * @param creditsApplied credits applied to student accounts
 * @param creditsInUse credits currently in active use
 * @param creditsRemaining credits remaining in student balance
 * @param backingRestricted whether backing is restricted
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmDeliveryBlockDto(
        @JsonProperty("credits_delivered") Long creditsDelivered,
        @JsonProperty("credits_applied") Long creditsApplied,
        @JsonProperty("credits_in_use") Long creditsInUse,
        @JsonProperty("credits_remaining") Long creditsRemaining,
        @JsonProperty("backing_restricted") Boolean backingRestricted
) {
}
