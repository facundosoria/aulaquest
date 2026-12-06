package com.utn.socialnotifications.chat.live;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.dto.UnreadBreakdown;
import java.util.List;

/**
 * The chat badge of one person: unread messages plus the message requests waiting in their inbox.
 *
 * <p>Requests in spam are reported apart and never light the badge, so somebody who shares no
 * course with the person cannot make it count.</p>
 *
 * @param total the number on the badge: {@code messages + requests_inbox}.
 * @param messages unread messages across the channels the person can still read.
 * @param requestsInbox pending requests from people who share a course with them.
 * @param requestsSpam pending requests from everybody else; not part of {@code total}.
 * @param channels unread messages per channel, for the conversation list.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatBadge(
        @JsonProperty("total") long total,
        @JsonProperty("messages") long messages,
        @JsonProperty("requests_inbox") long requestsInbox,
        @JsonProperty("requests_spam") long requestsSpam,
        @JsonProperty("channels") List<UnreadBreakdown.ChannelUnread> channels) {

    /**
     * Joins the unread messages and the pending requests.
     *
     * @param unread unread messages.
     * @param inbox pending requests in the inbox.
     * @param spam pending requests in spam.
     * @return the badge.
     */
    public static ChatBadge of(final UnreadBreakdown unread, final long inbox, final long spam) {
        return new ChatBadge(unread.total() + inbox, unread.total(), inbox, spam, unread.channels());
    }
}
