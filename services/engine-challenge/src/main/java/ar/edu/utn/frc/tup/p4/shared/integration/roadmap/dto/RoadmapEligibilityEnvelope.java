package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Platform envelope returned by Roadmap for successful API responses.
 * @param data eligibility decision
 * @param message optional platform message
 * @param success successful HTTP operation
 * @param timestamp envelope creation time
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoadmapEligibilityEnvelope(
        @JsonProperty("data") RoadmapEligibilityResponse data,
        @JsonProperty("message") String message,
        @JsonProperty("success") boolean success,
        @JsonProperty("timestamp") String timestamp) {
}
