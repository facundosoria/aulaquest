package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One person and course of a campaign audience.
 *
 * @param userId person identifier.
 * @param courseId course that legitimizes the contact.
 */
public record BroadcastAudienceResponse(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("course_id") UUID courseId) {
}
