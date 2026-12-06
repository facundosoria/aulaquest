package com.utn.socialnotifications.chat.broadcast;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A diffusion campaign sent by a professor or an admin.
 *
 * <p>The campaign keeps its header and the audience chosen when it was created. Every text sent to
 * that audience is a {@link ChatBroadcastMessage}; the recipients of each send keep their own
 * delivery result.</p>
 */
@Entity
@Table(name = "chat_broadcast")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension", "checkstyle:MissingJavadocMethod"})
public class ChatBroadcast {

    /** Name maximum length. */
    static final int NAME_LENGTH = 120;

    /** Idempotency key column length. */
    static final int REQUEST_ID_LENGTH = 160;

    /** Campaign identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Person who sent the campaign. */
    @Column(name = "sender_id", nullable = false, updatable = false)
    private UUID senderId;

    /** Campaign name shown in the history. */
    @Column(name = "name", nullable = false, length = NAME_LENGTH)
    private String name;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Optional client idempotency key. */
    @Column(name = "request_id", length = REQUEST_ID_LENGTH)
    private String requestId;

    /** Required by JPA. */
    protected ChatBroadcast() {
        // Required by JPA.
    }

    /**
     * Creates a campaign.
     *
     * @param campaignId identifier.
     * @param campaignSender sender.
     * @param campaignName name.
     * @param campaignCreatedAt creation instant.
     */
    public ChatBroadcast(final UUID campaignId, final UUID campaignSender, final String campaignName,
                         final Instant campaignCreatedAt) {
        this(campaignId, campaignSender, campaignName, campaignCreatedAt, null);
    }

    /**
     * Creates a campaign with an idempotency key.
     *
     * @param campaignId identifier.
     * @param campaignSender sender.
     * @param campaignName name.
     * @param campaignCreatedAt creation instant.
     * @param idempotencyKey client idempotency key, or null.
     */
    public ChatBroadcast(final UUID campaignId, final UUID campaignSender, final String campaignName,
                         final Instant campaignCreatedAt, final String idempotencyKey) {
        this.id = campaignId;
        this.senderId = campaignSender;
        this.name = campaignName;
        this.createdAt = campaignCreatedAt;
        this.requestId = idempotencyKey;
    }

    /**
     * Cipher context shared by every message of the campaign. The campaign context is kept so a
     * campaign created before the message thread existed can still be read after the migration.
     *
     * @param campaignId campaign identifier.
     * @return authenticated context.
     */
    public static String contentContext(final UUID campaignId) {
        return "chat_broadcast:" + campaignId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSenderId() {
        return senderId;
    }

    public String getName() {
        return name;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getRequestId() {
        return requestId;
    }
}
