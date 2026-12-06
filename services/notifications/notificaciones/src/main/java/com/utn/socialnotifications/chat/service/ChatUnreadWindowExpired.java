package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import java.time.Instant;
import java.util.UUID;

/**
 * In-process event emitted when an unread grouping window closes.
 *
 * @param recipient_id notification recipient.
 * @param channel_id conversation/channel identifier.
 * @param channel_type conversation kind for the eventual Kafka payload.
 * @param sender_id last sender in the window.
 * @param unread_count number of unread messages accumulated.
 * @param window_started_at first message timestamp of the window.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatUnreadWindowExpired(UUID recipient_id,
                                         UUID channel_id,
                                         RoomKind channel_type,
                                         UUID sender_id,
                                         int unread_count,
                                         Instant window_started_at) {
}
