package com.utn.socialnotifications.chat.request;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * The request that opens the DIRECT room of two people: "{Nombre} quiere enviarte un mensaje".
 *
 * <p>There is one per room, so one per pair. The requester's first message waits in the room and
 * is the preview; the recipient joins the room only when the request is accepted.</p>
 */
@Entity
@Table(name = "chat_message_request")
@SuppressWarnings("PMD.CommentSize")
public class MessageRequest {

    /** Enum column length. */
    private static final int STATUS_LENGTH = 20;

    /** Folder column length. */
    private static final int FOLDER_LENGTH = 10;

    /** Request identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** DIRECT room the request opens. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Person who wrote first. */
    @Column(name = "requester_id", nullable = false)
    private UUID requesterId;

    /** Person asked to accept. */
    @Column(name = "recipient_id", nullable = false)
    private UUID recipientId;

    /** Where the request stands. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private MessageRequestStatus status;

    /** Where the recipient finds it. */
    @Enumerated(EnumType.STRING)
    @Column(name = "folder", nullable = false, length = FOLDER_LENGTH)
    private MessageRequestFolder folder;

    /** Message shown as the preview, once it is stored. */
    @Column(name = "first_message_id")
    private UUID firstMessageId;

    /** When it was sent, or sent again after a declined one cooled down. */
    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    /** When the recipient accepted or declined it. */
    @Column(name = "decided_at")
    private Instant decidedAt;

    /** When the request last rang the recipient's bell; null until it rings once. */
    @Column(name = "notified_at")
    private Instant notifiedAt;

    /**
     * Required by JPA.
     */
    protected MessageRequest() {
        // Required by JPA.
    }

    /**
     * Creates a pending request.
     *
     * @param requestId request identifier.
     * @param channel DIRECT room.
     * @param requester person who writes first.
     * @param recipient person asked to accept.
     * @param requestFolder where the recipient finds it.
     * @param at when it is sent.
     */
    public MessageRequest(final UUID requestId, final UUID channel, final UUID requester, final UUID recipient,
                          final MessageRequestFolder requestFolder, final Instant at) {
        this.id = requestId;
        this.channelId = channel;
        this.requesterId = requester;
        this.recipientId = recipient;
        this.status = MessageRequestStatus.PENDING;
        this.folder = requestFolder;
        this.requestedAt = at;
    }

    /**
     * Whether this person may write the request's first message now: they are the requester, it is
     * pending and its first message is not stored yet (or was blocked and is being retried).
     *
     * @param senderId person writing.
     * @return true for that one message.
     */
    public boolean awaitsFirstMessageFrom(final UUID senderId) {
        return status == MessageRequestStatus.PENDING && firstMessageId == null && requesterId.equals(senderId);
    }

    /**
     * Whether the requester may send a new request after a decline.
     *
     * @param now current time.
     * @param cooldown how long a declined request blocks a new one.
     * @return true once the cooldown is over.
     */
    public boolean cooledDown(final Instant now, final Duration cooldown) {
        return status == MessageRequestStatus.DECLINED && decidedAt != null
                && !now.isBefore(decidedAt.plus(cooldown));
    }

    /**
     * Records the stored first message.
     *
     * @param messageId the message.
     */
    public void attachFirstMessage(final UUID messageId) {
        this.firstMessageId = messageId;
    }

    /**
     * Sends the request again after a declined one cooled down.
     *
     * @param requestFolder where the recipient finds it now.
     * @param at when it is sent again.
     */
    @SuppressWarnings("PMD.NullAssignment") // A renewed request has no preview and no decision yet.
    public void renew(final MessageRequestFolder requestFolder, final Instant at) {
        this.status = MessageRequestStatus.PENDING;
        this.folder = requestFolder;
        this.firstMessageId = null;
        this.requestedAt = at;
        this.decidedAt = null;
        this.notifiedAt = null;
    }

    /**
     * Records that the request already rang the recipient's bell.
     *
     * @param at notification instant.
     */
    public void markNotified(final Instant at) {
        this.notifiedAt = at;
    }

    /**
     * Accepts the request.
     *
     * @param at when.
     */
    public void accept(final Instant at) {
        this.status = MessageRequestStatus.ACCEPTED;
        this.decidedAt = at;
    }

    /**
     * Declines the request.
     *
     * @param at when.
     */
    public void decline(final Instant at) {
        this.status = MessageRequestStatus.DECLINED;
        this.decidedAt = at;
    }

    /**
     * Returns the identifier.
     *
     * @return the identifier.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Returns the DIRECT room.
     *
     * @return the room identifier.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Returns the requester.
     *
     * @return who wrote first.
     */
    public UUID getRequesterId() {
        return requesterId;
    }

    /**
     * Returns the recipient.
     *
     * @return who is asked to accept.
     */
    public UUID getRecipientId() {
        return recipientId;
    }

    /**
     * Returns the status.
     *
     * @return the status.
     */
    public MessageRequestStatus getStatus() {
        return status;
    }

    /**
     * Returns the folder.
     *
     * @return the folder.
     */
    public MessageRequestFolder getFolder() {
        return folder;
    }

    /**
     * Returns the preview message.
     *
     * @return its identifier, or {@code null} while it is not stored.
     */
    public UUID getFirstMessageId() {
        return firstMessageId;
    }

    /**
     * Returns when it was sent.
     *
     * @return the moment.
     */
    public Instant getRequestedAt() {
        return requestedAt;
    }

    /**
     * Returns when it was decided.
     *
     * @return the moment, or {@code null} while pending.
     */
    public Instant getDecidedAt() {
        return decidedAt;
    }

    /**
     * Returns when the request last rang the bell.
     *
     * @return the notification instant, or {@code null} when it never rang.
     */
    public Instant getNotifiedAt() {
        return notifiedAt;
    }
}
