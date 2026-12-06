package com.utn.socialnotifications.chat.conversation;

import java.util.UUID;

/**
 * A platform user as chat needs them: identity and role.
 *
 * @param id user identifier.
 * @param role role used by the conversation rules.
 */
public record Person(UUID id, ParticipantRole role) {
}
