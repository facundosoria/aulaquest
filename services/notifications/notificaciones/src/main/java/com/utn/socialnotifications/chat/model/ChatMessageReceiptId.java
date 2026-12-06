package com.utn.socialnotifications.chat.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of a delivery receipt: one row per message and recipient.
 */
public final class ChatMessageReceiptId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Message identifier. */
    private UUID messageId;

    /** Recipient identifier. */
    private UUID userId;

    /**
     * Required by JPA.
     */
    public ChatMessageReceiptId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param receiptMessageId message identifier.
     * @param receiptUserId recipient identifier.
     */
    public ChatMessageReceiptId(final UUID receiptMessageId, final UUID receiptUserId) {
        this.messageId = receiptMessageId;
        this.userId = receiptUserId;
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

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ChatMessageReceiptId that)) {
            return false;
        }
        return Objects.equals(messageId, that.messageId) && Objects.equals(userId, that.userId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(messageId, userId);
    }
}
