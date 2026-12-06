package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Platform envelope returned by Roadmap for a successful challenge-window response.
 * @param data resolved challenge window
 * @param message optional platform message
 * @param success successful HTTP operation
 * @param timestamp envelope creation time
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoadmapChallengeWindowEnvelope(
        @JsonProperty("data") RoadmapChallengeWindow data,
        @JsonProperty("message") String message,
        @JsonProperty("success") boolean success,
        @JsonProperty("timestamp") String timestamp) {
}
