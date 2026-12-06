package com.utn.socialnotifications.chat.broadcast;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One text sent inside a diffusion campaign.
 *
 * <p>A campaign keeps its audience and can receive more texts over time. Each row owns the
 * encrypted body and the delivery counters of that send, while the recipient rows keep the result
 * for every person.</p>
 */
@Entity
@Table(name = "chat_broadcast_message")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension", "checkstyle:MissingJavadocMethod"})
public class ChatBroadcastMessage {

    /** Encrypted body column length. */
    private static final int BODY_LENGTH = 9000;

    /** Idempotency key column length. */
    private static final int REQUEST_ID_LENGTH = 160;

    /** Message identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Campaign it belongs to. */
    @Column(name = "broadcast_id", nullable = false, updatable = false)
    private UUID broadcastId;

    /** Encrypted message body. */
    @Column(name = "body", nullable = false, length = BODY_LENGTH)
    private String storedBody;

    /** When this text was sent. */
    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    /** Optional client idempotency key for appending this message. */
    @Column(name = "request_id", length = REQUEST_ID_LENGTH)
    private String requestId;

    /** Recipients considered by this send. */
    @Column(name = "recipient_count", nullable = false)
    private int recipientCount;

    /** Recipients whose private message was stored. */
    @Column(name = "sent_count", nullable = false)
    private int sentCount;

    /** Recipients whose private message failed. */
    @Column(name = "failed_count", nullable = false)
    private int failedCount;

    /** Required by JPA. */
    protected ChatBroadcastMessage() {
        // Required by JPA.
    }

    /**
     * Creates a campaign message.
     *
     * @param messageId identifier.
     * @param campaignId campaign identifier.
     * @param messageStoredBody encrypted body.
     * @param messageSentAt send instant.
     * @param recipients recipients considered.
     */
    public ChatBroadcastMessage(final UUID messageId, final UUID campaignId,
                                final String messageStoredBody, final Instant messageSentAt,
                                final int recipients) {
        this(messageId, campaignId, messageStoredBody, messageSentAt, recipients, null);
    }

    /**
     * Creates a campaign message with an idempotency key.
     *
     * @param messageId identifier.
     * @param campaignId campaign identifier.
     * @param messageStoredBody encrypted body.
     * @param messageSentAt send instant.
     * @param recipients recipients considered.
     * @param idempotencyKey client idempotency key, or null.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatBroadcastMessage(final UUID messageId, final UUID campaignId,
                                final String messageStoredBody, final Instant messageSentAt,
                                final int recipients, final String idempotencyKey) {
        this.id = messageId;
        this.broadcastId = campaignId;
        this.storedBody = messageStoredBody;
        this.sentAt = messageSentAt;
        this.recipientCount = recipients;
        this.requestId = idempotencyKey;
    }


    /**
     * Records the final delivery counters.
     *
     * @param sent recipients delivered.
     * @param failed recipients that failed.
     */
    public void updateCounts(final int sent, final int failed) {
        this.sentCount = sent;
        this.failedCount = failed;
    }

    public UUID getId() {
        return id;
    }

    public UUID getBroadcastId() {
        return broadcastId;
    }

    public String getStoredBody() {
        return storedBody;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public String getRequestId() {
        return requestId;
    }

    public int getRecipientCount() {
        return recipientCount;
    }

    public int getSentCount() {
        return sentCount;
    }

    public int getFailedCount() {
        return failedCount;
    }
}
