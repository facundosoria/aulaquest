package com.utn.socialnotifications.chat.broadcast;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * One recipient of a diffusion campaign.
 */
@Entity
@Table(name = "chat_broadcast_recipient")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension", "checkstyle:MissingJavadocMethod",
        "PMD.NullAssignment"})
public class ChatBroadcastRecipient {

    /** Status column length. */
    private static final int STATUS_LENGTH = 20;

    /** Error column length. */
    private static final int ERROR_LENGTH = 500;

    /** Row identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Campaign it belongs to. */
    @Column(name = "broadcast_id", nullable = false, updatable = false)
    private UUID broadcastId;

    /** Message of the campaign this delivery belongs to. */
    @Column(name = "broadcast_message_id", nullable = false, updatable = false)
    private UUID broadcastMessageId;

    /** Person written to. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Course that legitimizes the contact. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Direct room used for the private message. */
    @Column(name = "channel_id")
    private UUID channelId;

    /** Stored private message. */
    @Column(name = "message_id")
    private UUID messageId;

    /** Delivery result. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private BroadcastRecipientStatus status;

    /** Failure detail, or {@code null}. */
    @Column(name = "error", length = ERROR_LENGTH)
    private String error;

    /** Required by JPA. */
    protected ChatBroadcastRecipient() {
        // Required by JPA.
    }

    /**
     * Creates a recipient row.
     *
     * @param rowId row identifier.
     * @param campaignId campaign identifier.
     * @param campaignMessageId campaign message identifier.
     * @param recipientId recipient.
     * @param recipientCourseId course context.
     */
    public ChatBroadcastRecipient(final UUID rowId, final UUID campaignId,
                                  final UUID campaignMessageId, final UUID recipientId,
                                  final UUID recipientCourseId) {
        this.id = rowId;
        this.broadcastId = campaignId;
        this.broadcastMessageId = campaignMessageId;
        this.userId = recipientId;
        this.courseId = recipientCourseId;
        this.status = BroadcastRecipientStatus.FAILED;
    }

    /**
     * Marks the message as delivered.
     *
     * @param roomId direct room.
     * @param storedMessageId stored message.
     */
    public void sent(final UUID roomId, final UUID storedMessageId) {
        this.channelId = roomId;
        this.messageId = storedMessageId;
        this.status = BroadcastRecipientStatus.SENT;
        this.error = null;
    }

    /**
     * Marks the message as failed.
     *
     * @param reason failure detail.
     */
    public void failed(final String reason) {
        this.status = BroadcastRecipientStatus.FAILED;
        this.error = reason == null ? null : reason.substring(0, Math.min(reason.length(), ERROR_LENGTH));
    }

    public UUID getId() {
        return id;
    }

    public UUID getBroadcastId() {
        return broadcastId;
    }

    public UUID getBroadcastMessageId() {
        return broadcastMessageId;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getCourseId() {
        return courseId;
    }

    public UUID getChannelId() {
        return channelId;
    }

    public UUID getMessageId() {
        return messageId;
    }

    public BroadcastRecipientStatus getStatus() {
        return status;
    }

    public String getError() {
        return error;
    }
}
