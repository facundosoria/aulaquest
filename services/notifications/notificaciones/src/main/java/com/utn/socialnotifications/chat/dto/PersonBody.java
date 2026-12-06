package com.utn.socialnotifications.chat.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * User facts sent by identity or by the courses service.
 *
 * @param id user identifier.
 * @param role role used by the conversation rules.
 */
public record PersonBody(
        @JsonProperty("id") @NotNull UUID id,
        @JsonProperty("role") @NotNull ParticipantRole role) {
}
