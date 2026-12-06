package com.utn.socialnotifications.chat.group;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * An invitation to join a friend group (HU-06 T03). The invited person becomes a member only when
 * they accept it; until then the group does not list them.
 */
@Entity
@Table(name = "chat_room_invitation")
@SuppressWarnings("PMD.CommentSize")
public class GroupInvitation {

    /** Status column length. */
    private static final int STATUS_LENGTH = 20;

    /** Invitation id. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Friend group the person is invited to. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Member who sent the invitation. */
    @Column(name = "inviter_id", nullable = false, updatable = false)
    private UUID inviterId;

    /** Person invited. */
    @Column(name = "invitee_id", nullable = false, updatable = false)
    private UUID inviteeId;

    /** Where the invitation stands. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private GroupInvitationStatus status;

    /** When it was sent. */
    @Column(name = "invited_at", nullable = false, updatable = false)
    private Instant invitedAt;

    /** When the invited person accepted or declined it; null while pending. */
    @Column(name = "decided_at")
    private Instant decidedAt;

    /**
     * Required by JPA.
     */
    protected GroupInvitation() {
        // Required by JPA.
    }

    /**
     * Creates a pending invitation.
     *
     * @param invitationId invitation id.
     * @param channel friend group.
     * @param inviter member who invites.
     * @param invitee person invited.
     * @param at when it was sent.
     */
    public GroupInvitation(final UUID invitationId, final UUID channel, final UUID inviter, final UUID invitee,
                           final Instant at) {
        this.id = invitationId;
        this.channelId = channel;
        this.inviterId = inviter;
        this.inviteeId = invitee;
        this.status = GroupInvitationStatus.PENDING;
        this.invitedAt = at;
    }

    /**
     * Whether the invited person can still answer it.
     *
     * @return true while pending.
     */
    public boolean isPending() {
        return status == GroupInvitationStatus.PENDING;
    }

    /**
     * The invited person accepted it.
     *
     * @param at when.
     */
    public void accept(final Instant at) {
        this.status = GroupInvitationStatus.ACCEPTED;
        this.decidedAt = at;
    }

    /**
     * The invited person declined it.
     *
     * @param at when.
     */
    public void decline(final Instant at) {
        this.status = GroupInvitationStatus.DECLINED;
        this.decidedAt = at;
    }

    /**
     * Returns the invitation id.
     *
     * @return id.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Returns the friend group.
     *
     * @return channel id.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Returns the member who sent it.
     *
     * @return inviter id.
     */
    public UUID getInviterId() {
        return inviterId;
    }

    /**
     * Returns the person invited.
     *
     * @return invitee id.
     */
    public UUID getInviteeId() {
        return inviteeId;
    }

    /**
     * Returns where it stands.
     *
     * @return status.
     */
    public GroupInvitationStatus getStatus() {
        return status;
    }

    /**
     * Returns when it was sent.
     *
     * @return timestamp.
     */
    public Instant getInvitedAt() {
        return invitedAt;
    }

    /**
     * Returns when it was answered.
     *
     * @return timestamp, or null while pending.
     */
    public Instant getDecidedAt() {
        return decidedAt;
    }
}
