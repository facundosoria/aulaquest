package com.utn.socialnotifications.chat.message.clear;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Personal clear mark for a user–channel pair (HU-10 T01).
 *
 * <p>A clear mark records the instant at which a user chose to "empty" their view of a
 * conversation. Messages sent before that instant are hidden for that user only; the actual
 * rows remain in {@code chat_message} untouched (BR-02). A second clear in the same
 * conversation replaces the existing mark (BR-01: at most one mark per user+channel pair).</p>
 */
@Entity
@Table(name = "chat_room_clear_mark")
@SuppressWarnings("PMD.CommentSize")
public class ChatRoomClearMark {

    /** Surrogate primary key. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** User who cleared the conversation. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Channel that was cleared. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Instant of the clear; updated on a second clear (BR-01). */
    @Column(name = "cleared_at", nullable = false)
    private Instant clearedAt;

    /** JPA. */
    protected ChatRoomClearMark() {
    }

    /**
     * Creates a new clear mark.
     *
     * @param rowId surrogate id.
     * @param user user who cleared.
     * @param channel channel cleared.
     * @param cleared instant of the clear.
     */
    public ChatRoomClearMark(final UUID rowId, final UUID user, final UUID channel, final Instant cleared) {
        this.id = rowId;
        this.userId = user;
        this.channelId = channel;
        this.clearedAt = cleared;
    }

    /**
     * Gets the surrogate id.
     *
     * @return surrogate id.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the user who cleared.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the channel cleared.
     *
     * @return channel identifier.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Gets the instant of the last clear.
     *
     * @return clear instant.
     */
    public Instant getClearedAt() {
        return clearedAt;
    }

    /**
     * Updates the timestamp when the user clears the same conversation again (BR-01).
     *
     * @param newInstant new clear instant.
     */
    public void updateClearedAt(final Instant newInstant) {
        this.clearedAt = newInstant;
    }
}
