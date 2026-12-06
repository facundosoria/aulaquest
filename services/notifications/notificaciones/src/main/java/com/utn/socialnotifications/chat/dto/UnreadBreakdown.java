package com.utn.socialnotifications.chat.dto;

import java.util.List;
import java.util.UUID;

/**
 * Unread messages of one person, as a total and per channel.
 *
 * @param total unread messages across every channel.
 * @param channels one entry per channel that still has unread messages.
 */
public record UnreadBreakdown(long total, List<ChannelUnread> channels) {

    /**
     * Unread messages of one channel.
     *
     * @param channelId channel identifier.
     * @param count unread messages in that channel.
     */
    public record ChannelUnread(UUID channelId, long count) {
    }
}
