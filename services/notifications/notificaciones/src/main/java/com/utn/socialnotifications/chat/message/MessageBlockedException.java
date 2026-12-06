package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import java.util.UUID;

/**
 * Moderation blocked the message. It is stored as blocked and does not enter the room.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public final class MessageBlockedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Identifier of the stored, blocked message. */
    private final UUID blockedMessageId;

    /** Destination channel identifier, if known. */
    private final UUID targetChannelId;

    /** Client-generated correlation identifier, if provided. */
    private final UUID correlationId;

    /** Severity level assigned by the moderator, if available (HU-12 T04). */
    private final ModerationSeverity severity;

    /**
     * Creates the refusal with the message identifier only.
     *
     * @param messageId identifier of the stored, blocked message.
     */
    public MessageBlockedException(final UUID messageId) {
        this(messageId, null, null, null);
    }

    /**
     * Creates the refusal with message, channel, and client correlation identifiers.
     *
     * @param messageId identifier of the stored, blocked message.
     * @param channel destination channel identifier.
     * @param correlation client-generated identifier used for UI correlation.
     */
    public MessageBlockedException(final UUID messageId, final UUID channel, final UUID correlation) {
        this(messageId, channel, correlation, null);
    }

    /**
     * Creates the refusal with all fields including severity.
     *
     * @param messageId identifier of the stored, blocked message.
     * @param channel destination channel identifier.
     * @param correlation client-generated identifier used for UI correlation.
     * @param level severity level assigned by the moderator.
     */
    public MessageBlockedException(final UUID messageId, final UUID channel, final UUID correlation,
                                   final ModerationSeverity level) {
        super("MODERATION_BLOCKED");
        this.blockedMessageId = messageId;
        this.targetChannelId = channel;
        this.correlationId = correlation;
        this.severity = level;
    }

    /**
     * Gets the identifier of the blocked message.
     *
     * @return message identifier.
     */
    public UUID messageId() {
        return blockedMessageId;
    }

    /**
     * Gets the identifier of the destination channel.
     *
     * @return destination channel identifier, or null when unknown.
     */
    public UUID channelId() {
        return targetChannelId;
    }

    /**
     * Gets the client correlation identifier.
     *
     * @return client correlation identifier, or null when not provided.
     */
    public UUID clientMessageId() {
        return correlationId;
    }

    /**
     * Gets the severity level assigned by the moderator.
     *
     * @return severity, or null when not determined.
     */
    public ModerationSeverity severity() {
        return severity;
    }
}
