package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Complete replacement of the assistant usage budget of a challenge.
 * @param maxTurns most student turns per attempt, or null for unlimited
 */
public record AssistantUsageBudgetRequest(
        @JsonProperty("max_turns") Integer maxTurns) { }
