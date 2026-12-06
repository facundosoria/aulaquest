package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Number of attempts of a course that have not reached a final state.
 *
 * @param openCount attempts still open in the course
 */
public record OpenAttemptCountResponse(
        @JsonProperty("open_count")
        long openCount) {
}
