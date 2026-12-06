package com.utn.socialnotifications.chat.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Opens a direct room, or returns the one that already exists.
 *
 * @param actor person starting the conversation.
 * @param peer the other person.
 * @param course course facts. Null for staff and for an admin talking to anyone.
 * @param reason motive of contact of a support channel. Null for every other kind.
 */
public record OpenConversationRequest(
        @JsonProperty("actor") @NotNull @Valid PersonBody actor,
        @JsonProperty("peer") @NotNull @Valid PersonBody peer,
        @JsonProperty("course") @Valid CourseBody course,
        @JsonProperty("reason") @Size(max = MAX_REASON_LENGTH) String reason) {

    /** Maximum allowed characters for contact reason. */
    public static final int MAX_REASON_LENGTH = 255;

    /**
     * Opens without a motive, for every room that is not a support one.
     *
     * @param actorBody person starting the conversation.
     * @param peerBody the other person.
     * @param courseBody course facts, possibly null.
     */
    public OpenConversationRequest(final PersonBody actorBody, final PersonBody peerBody,
                                   final CourseBody courseBody) {
        this(actorBody, peerBody, courseBody, null);
    }
}
