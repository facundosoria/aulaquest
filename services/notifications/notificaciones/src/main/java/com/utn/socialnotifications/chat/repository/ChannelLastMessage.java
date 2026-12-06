package com.utn.socialnotifications.chat.repository;

import java.time.Instant;
import java.util.UUID;

/**
 * Moment of the newest message everyone in a room can read.
 *
 * @param channelId room identifier.
 * @param lastMessageAt creation time of its newest visible message.
 */
public record ChannelLastMessage(UUID channelId, Instant lastMessageAt) {
}
