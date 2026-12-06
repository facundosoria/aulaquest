package com.utn.socialnotifications.chat.dto;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload for an unread chat window event.
 *
 * @param recipientId notification recipient.
 * @param channelId conversation/channel identifier.
 * @param channelType conversation kind.
 * @param senderId last sender in the window.
 * @param unreadCount messages accumulated in the window.
 * @param windowStartedAt first message timestamp.
 */
@SuppressWarnings("PMD.CommentSize")
public record UnreadWindowEventPayload(UUID recipientId,
                                       UUID channelId,
                                       RoomKind channelType,
                                       UUID senderId,
                                       int unreadCount,
                                       Instant windowStartedAt) {
}
