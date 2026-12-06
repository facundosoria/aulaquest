package com.utn.socialnotifications.chat.live;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.model.ModerationCopy;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Event broadcasted via WebSocket STOMP when a message is moderated/blocked (RF-CHT-14, RF-CHT-11).
 * Destination: /topic/channels/{channelId}
 *
 * @param eventType type discriminator ("MESSAGE_MODERATED").
 * @param messageId moderated message identifier.
 * @param channelId channel identifier.
 * @param deliveryStatus delivery status ("BLOCKED").
 * @param moderationStatus moderation status ("BLOCKED").
 * @param displayMessage user-facing copy (deleted, in review, or original text on allow).
 * @param timestamp instant when moderation occurred.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatMessageModeratedEvent(
        @JsonProperty("eventType") String eventType,
        @JsonProperty("messageId") UUID messageId,
        @JsonProperty("channelId") UUID channelId,
        @JsonProperty("deliveryStatus") String deliveryStatus,
        @JsonProperty("moderationStatus") String moderationStatus,
        @JsonProperty("displayMessage") String displayMessage,
        @JsonProperty("timestamp") Instant timestamp) {

    /** Default placeholder message for blocked messages in UI. */
    public static final String DEFAULT_DISPLAY_MESSAGE = ModerationCopy.DELETED;

    /** Event type discriminator. */
    public static final String EVENT_TYPE = "MESSAGE_MODERATED";

    /**
     * Factory method creating a blocked message moderation event.
     *
     * @param messageId unique identifier of the blocked message.
     * @param channelId channel the message belongs to.
     * @return constructed event payload.
     */
    public static ChatMessageModeratedEvent blocked(final UUID messageId, final UUID channelId) {
        return new ChatMessageModeratedEvent(
                EVENT_TYPE,
                messageId,
                channelId,
                "BLOCKED",
                "BLOCKED",
                DEFAULT_DISPLAY_MESSAGE,
                Instant.now()
        );
    }

    /**
     * Factory for a published message waiting for LLM review after a report.
     *
     * @param messageId unique identifier of the message.
     * @param channelId channel the message belongs to.
     * @return constructed event payload.
     */
    public static ChatMessageModeratedEvent inReview(final UUID messageId, final UUID channelId) {
        return new ChatMessageModeratedEvent(
                EVENT_TYPE,
                messageId,
                channelId,
                ModerationStatus.PENDING.name(),
                ModerationStatus.PENDING.name(),
                ModerationCopy.IN_REVIEW,
                Instant.now()
        );
    }

    /**
     * Factory for an LLM allow after a report: the original text is shown again.
     *
     * @param messageId unique identifier of the message.
     * @param channelId channel the message belongs to.
     * @param content original message text.
     * @return constructed event payload.
     */
    public static ChatMessageModeratedEvent released(final UUID messageId, final UUID channelId,
                                                     final String content) {
        return new ChatMessageModeratedEvent(
                EVENT_TYPE,
                messageId,
                channelId,
                "DELIVERED",
                ModerationStatus.ALLOWED.name(),
                content,
                Instant.now()
        );
    }
}
