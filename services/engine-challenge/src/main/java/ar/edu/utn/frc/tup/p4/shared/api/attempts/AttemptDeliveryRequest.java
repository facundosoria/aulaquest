package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Generic HTTP contract for the resolution submitted with an attempt.
 *
 * @param resolution generic resolution payload
 */
public record AttemptDeliveryRequest(
        @NotNull JsonNode resolution) {
}
