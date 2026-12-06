package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Outcome of a gate attempt. A failed attempt carries only what is missing and never changes the state.
 * @param passed whether every pattern matched
 * @param failedChecks the missing messages of the patterns that did not match, empty when passed
 * @param state the updated state, present only when the attempt passed
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record GateAttemptResponse(
        @JsonProperty("passed") boolean passed,
        @JsonProperty("failed_checks") List<String> failedChecks,
        @JsonProperty("state") AttemptStateResponse state) {
}
