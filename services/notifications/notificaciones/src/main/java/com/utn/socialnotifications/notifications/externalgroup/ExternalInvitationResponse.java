package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * An invite to a course group that the student has not answered yet.
 *
 * @param courseId course of the group.
 * @param courseName course name, or {@code null} when the course has not been named yet.
 * @param channel {@code TELEGRAM} or {@code DISCORD}.
 * @param inviteUrl link that opens the group.
 * @param invitedAt last change of the course groups, which published this invite.
 */
@SuppressWarnings("PMD.CommentSize")
public record ExternalInvitationResponse(
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("course_name") String courseName,
        @JsonProperty("channel") ExternalGroupChannel channel,
        @JsonProperty("invite_url") String inviteUrl,
        @JsonProperty("invited_at") Instant invitedAt) {
}
