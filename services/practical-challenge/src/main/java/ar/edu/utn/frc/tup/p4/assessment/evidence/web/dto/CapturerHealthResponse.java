package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CapturerHealth;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Health of a capture component on the wire (CON-502).
 *
 * @param component the capturer component
 * @param state ACTIVE or INTERRUPTED
 * @param reason the last reported reason, or null
 * @param observedAt when the state was last reported
 */
public record CapturerHealthResponse(String component, String state, String reason,
        @JsonProperty("observed_at") Instant observedAt) {

    /**
     * Maps the domain health to the wire response.
     * @param health the domain health
     * @return the wire response
     */
    public static CapturerHealthResponse from(CapturerHealth health) {
        return new CapturerHealthResponse(health.component(), health.state(), health.reason(),
                health.observedAt());
    }
}
