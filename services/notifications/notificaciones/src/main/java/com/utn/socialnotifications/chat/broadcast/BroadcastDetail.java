package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Campaign header and audience, used to reopen a diffusion from the history.
 *
 * @param broadcastId campaign identifier.
 * @param name campaign name.
 * @param createdAt creation instant.
 * @param recipientCount audience size.
 * @param courseNames distinct course names of the audience.
 * @param messageCount messages sent inside the campaign.
 * @param recipients audience to reuse for the next send.
 */
@SuppressWarnings("PMD.CommentSize")
public record BroadcastDetail(
        @JsonProperty("broadcast_id") UUID broadcastId,
        @JsonProperty("name") String name,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("recipient_count") int recipientCount,
        @JsonProperty("course_names") List<String> courseNames,
        @JsonProperty("message_count") long messageCount,
        @JsonProperty("recipients") List<BroadcastAudienceResponse> recipients) {
}
