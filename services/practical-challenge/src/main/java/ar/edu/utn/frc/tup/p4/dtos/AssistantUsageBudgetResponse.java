package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Current assistant usage budget of a challenge.
 * @param challengeId challenge the budget belongs to
 * @param maxTurns most student turns per attempt, or null for unlimited
 * @param updatedAt last replacement, or null when never
 */
public record AssistantUsageBudgetResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("max_turns") Integer maxTurns,
        @JsonProperty("updated_at") Instant updatedAt) { }
