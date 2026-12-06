package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Complete replacement of the assistant limits.
 * @param socraticTutorMaxTokens socratic tutor limit, or null for none
 * @param assistedMaxTokens assisted limit, or null for none
 * @param agentMaxTokens agent limit, or null for none
 */
public record AssistantTokenCapsRequest(
        @JsonProperty("socratic_tutor_max_tokens") Integer socraticTutorMaxTokens,
        @JsonProperty("assisted_max_tokens") Integer assistedMaxTokens,
        @JsonProperty("agent_max_tokens") Integer agentMaxTokens) { }
