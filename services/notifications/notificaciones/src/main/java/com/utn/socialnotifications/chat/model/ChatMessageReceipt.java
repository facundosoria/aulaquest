package com.utn.socialnotifications.chat.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Delivery and read state of one message for one recipient.
 *
 * <p>This table is the source of truth for the unread counter. The Redis layer caches it and can
 * always rebuild from here, so a recipient never sees a wrong number.</p>
 */
@Entity
@Table(name = "chat_message_receipt")
@IdClass(ChatMessageReceiptId.class)
@SuppressWarnings("PMD.CommentSize")
public class ChatMessageReceipt {

    /** Message identifier. */
    @Id
    @Column(name = "message_id", nullable = false, updatable = false)
    private UUID messageId;

    /** Recipient identifier. */
    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** When the message reached the recipient. */
    @Column(name = "delivered_at")
    private Instant deliveredAt;

    /** When the recipient read it. Never set before delivery. */
    @Column(name = "read_at")
    private Instant readAt;

    /**
     * Required by JPA.
     */
    protected ChatMessageReceipt() {
        // Required by JPA.
    }

    /**
     * Creates a receipt for a message that has not been delivered yet.
     *
     * @param receiptMessageId message identifier.
     * @param receiptUserId recipient identifier.
     */
    public ChatMessageReceipt(final UUID receiptMessageId, final UUID receiptUserId) {
        this.messageId = receiptMessageId;
        this.userId = receiptUserId;
    }

    /**
     * Records delivery.
     *
     * @param deliveryTimestamp when the message reached the recipient.
     */
    public void markDelivered(final Instant deliveryTimestamp) {
        this.deliveredAt = deliveryTimestamp;
    }

    /**
     * Records that the recipient read the message, and its delivery if it was not recorded yet.
     *
     * <p>Reading implies delivery, and the database rejects a read without one: somebody who opens
     * the room while offline receipts are still pending would otherwise produce that row.</p>
     *
     * @param readTimestamp when the recipient read it.
     */
    public void markRead(final Instant readTimestamp) {
        if (this.deliveredAt == null) {
            this.deliveredAt = readTimestamp;
        }
        this.readAt = readTimestamp;
    }

    /**
     * Returns whether the recipient still has to read this message.
     *
     * @return true while unread.
     */
    public boolean isUnread() {
        return readAt == null;
    }

    /**
     * Gets the message identifier.
     *
     * @return message identifier.
     */
    public UUID getMessageId() {
        return messageId;
    }

    /**
     * Gets the recipient identifier.
     *
     * @return recipient identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the delivery timestamp.
     *
     * @return delivery timestamp, or null when not delivered yet.
     */
    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    /**
     * Gets the read timestamp.
     *
     * @return read timestamp, or null while unread.
     */
    public Instant getReadAt() {
        return readAt;
    }
}
