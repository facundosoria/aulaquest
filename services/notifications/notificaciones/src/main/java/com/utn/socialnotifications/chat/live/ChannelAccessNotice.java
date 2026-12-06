package com.utn.socialnotifications.chat.live;

import java.util.UUID;

/**
 * Tells a connected client that a channel stopped accepting messages.
 *
 * @param channelId channel that closed.
 * @param status persisted status, {@code READ_ONLY}.
 */
public record ChannelAccessNotice(UUID channelId, String status) {
}
