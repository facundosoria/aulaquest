package com.utn.socialnotifications.chat.broadcast;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One recipient chosen by the sender.
 *
 * @param userId person written to.
 * @param courseId course that legitimizes the contact.
 */
public record BroadcastRecipientRequest(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("course_id") UUID courseId) {
}
