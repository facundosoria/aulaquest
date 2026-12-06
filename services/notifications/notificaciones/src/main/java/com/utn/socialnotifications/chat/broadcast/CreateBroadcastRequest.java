package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Body of a diffusion campaign.
 *
 * @param name campaign name shown in the history.
 * @param body private text sent to every recipient.
 * @param recipients people and course contexts to reach.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record CreateBroadcastRequest(
        @JsonProperty("name") String name,
        @JsonProperty("body") String body,
        @JsonProperty("recipients") List<BroadcastRecipientRequest> recipients) {

    /**
     * Keeps the recipient list immutable and never null.
     *
     * @param name campaign name.
     * @param body private text.
     * @param recipients people to reach.
     */
    public CreateBroadcastRequest {
        recipients = recipients == null ? List.of() : List.copyOf(recipients);
    }
}
