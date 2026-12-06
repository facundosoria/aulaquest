package com.utn.socialnotifications.chat.mute.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One person's decision to stop being notified about one channel.
 *
 * <p>It is a preference of its owner, not state of the channel: nobody else can read it and it says
 * nothing about the membership. A channel with no row here is audible, so the absence of a row and
 * {@code muted = false} mean the same thing, which is what makes muting idempotent (HU3/17).</p>
 *
 * <p>Unmuting flips the flag instead of deleting the row, so {@code updatedAt} keeps saying when the
 * person last changed their mind.</p>
 */
@Entity
@Table(name = "chat_channel_mute")
@IdClass(ChatChannelMuteId.class)
@SuppressWarnings("PMD.CommentSize")
public class ChatChannelMute {

    /** User identifier. */
    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Channel identifier. */
    @Id
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** True while the person does not want to be notified about this channel. */
    @Column(name = "muted", nullable = false)
    private boolean muted;

    /** When the preference last changed. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected ChatChannelMute() {
        // Required by JPA.
    }

    /**
     * Records a preference for a channel.
     *
     * @param muteChannelId channel identifier.
     * @param muteUserId user identifier.
     * @param isMuted true to stop the notifications of this channel.
     * @param changedAt moment the preference was set.
     */
    public ChatChannelMute(final UUID muteChannelId, final UUID muteUserId,
                           final boolean isMuted, final Instant changedAt) {
        this.channelId = muteChannelId;
        this.userId = muteUserId;
        this.muted = isMuted;
        this.updatedAt = changedAt;
    }

    /**
     * Applies a new preference, keeping the row.
     *
     * @param isMuted true to stop the notifications of this channel.
     * @param changedAt moment the preference changed.
     */
    public void change(final boolean isMuted, final Instant changedAt) {
        this.muted = isMuted;
        this.updatedAt = changedAt;
    }

    /**
     * Gets the user identifier.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the channel identifier.
     *
     * @return channel identifier.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Returns whether the person silenced this channel.
     *
     * @return true while the channel is muted.
     */
    public boolean isMuted() {
        return muted;
    }

    /**
     * Gets the moment the preference last changed.
     *
     * @return last update timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
