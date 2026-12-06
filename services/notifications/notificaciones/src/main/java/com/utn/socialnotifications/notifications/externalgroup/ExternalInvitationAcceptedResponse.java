package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Answer to accepting an invite: the link the student is sent to.
 *
 * @param inviteUrl link that opens the group.
 */
public record ExternalInvitationAcceptedResponse(@JsonProperty("invite_url") String inviteUrl) {
}
