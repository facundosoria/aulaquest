package com.utn.socialnotifications.chat.conversation;

import java.util.UUID;

/**
 * Someone, or the course group, that the actor may see in the directory.
 *
 * @param kind conversation kind.
 * @param courseId course binding. Absent for staff and admin offers.
 * @param peerId the other person. Absent for the group room.
 * @param access whether a new or existing room of this offer would accept messages.
 */
@SuppressWarnings("PMD.CommentSize")
public record ConversationOffer(RoomKind kind, UUID courseId, UUID peerId, RoomAccess access) {
}
