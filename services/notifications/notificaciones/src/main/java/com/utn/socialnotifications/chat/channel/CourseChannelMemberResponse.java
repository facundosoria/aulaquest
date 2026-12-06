package com.utn.socialnotifications.chat.channel;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import java.util.UUID;

/**
 * One member of a course channel, as the metadata endpoint reports it.
 *
 * @param userId member identifier.
 * @param role role the member holds in the channel.
 */
public record CourseChannelMemberResponse(UUID userId, ParticipantRole role) {
}
