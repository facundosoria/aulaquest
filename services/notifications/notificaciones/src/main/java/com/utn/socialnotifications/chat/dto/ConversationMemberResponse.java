package com.utn.socialnotifications.chat.dto;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import java.util.UUID;

/**
 * One person in a conversation, with the role they hold in that room.
 *
 * <p>A list of ids is not enough: a group room opened from the conversation row
 * has to tell a teacher from a student without a second request.</p>
 *
 * @param userId member identifier.
 * @param role role the member holds in the channel.
 */
@SuppressWarnings("PMD.CommentSize")
public record ConversationMemberResponse(UUID userId, ParticipantRole role) {
}
