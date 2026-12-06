package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Body of a new text added to an existing diffusion campaign.
 *
 * @param body text to send to the campaign audience.
 */
public record AppendBroadcastMessageRequest(
        @JsonProperty("body") String body) {
}
