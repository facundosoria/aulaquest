package com.utn.socialnotifications.chat.pin;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Pinned messages of a channel, newest first.
 *
 * @param pinnedMessages up to three messages.
 */
public record PinnedMessagesResponse(
        @JsonProperty("pinned_messages") List<PinnedMessageResponse> pinnedMessages) {
}
