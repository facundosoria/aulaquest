package com.utn.socialnotifications.chat.channel;

import java.time.Instant;
import java.util.List;

/**
 * A page of channel history, oldest cursor last for the next request (HU3/1, T06).
 *
 * @param messages messages of the page, newest first.
 * @param nextCursor timestamp for the next request, null at the end.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChannelMessagePage(List<ChannelMessageResponse> messages, Instant nextCursor) {
}
