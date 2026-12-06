package com.utn.socialnotifications.chat.group;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * A pending invitation to a friend group, as the invited person sees it (HU-06 T03).
 *
 * @param invitationId invitation id, used to accept or decline it.
 * @param channelId friend group.
 * @param groupTitle name of the group.
 * @param inviterId member who sent it.
 * @param inviterName display name of that member, or null when Users cannot name them.
 * @param invitedAt when it was sent.
 */
@SuppressWarnings("PMD.CommentSize")
public record GroupInvitationResponse(
        @JsonProperty("invitation_id") UUID invitationId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("group_title") String groupTitle,
        @JsonProperty("inviter_id") UUID inviterId,
        @JsonProperty("inviter_name") String inviterName,
        @JsonProperty("invited_at") Instant invitedAt) {
}
