package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Current assistant limits for a challenge.
 * @param challengeId challenge the limits belong to
 * @param socraticTutorMaxTokens socratic tutor limit, or null
 * @param assistedMaxTokens assisted limit, or null
 * @param agentMaxTokens agent limit, or null
 * @param updatedAt last replacement, or null when never
 */
public record AssistantTokenCapsResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("socratic_tutor_max_tokens") Integer socraticTutorMaxTokens,
        @JsonProperty("assisted_max_tokens") Integer assistedMaxTokens,
        @JsonProperty("agent_max_tokens") Integer agentMaxTokens,
        @JsonProperty("updated_at") Instant updatedAt) { }
