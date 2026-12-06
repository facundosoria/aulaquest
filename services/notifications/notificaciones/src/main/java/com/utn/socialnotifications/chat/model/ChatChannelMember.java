package com.utn.socialnotifications.chat.model;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Somebody who belongs, or belonged, to a channel.
 *
 * <p>Leaving does not delete the row: it sets {@code leftAt}, so the membership history survives.
 * The schema only forbids two <em>active</em> rows for the same pair, which is what lets a person
 * be added back later.</p>
 */
@Entity
@Table(name = "chat_channel_member")
@SuppressWarnings("PMD.CommentSize")
public class ChatChannelMember {

    /** Enum column length. */
    private static final int ENUM_LENGTH = 20;

    /** Membership identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Channel identifier. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** User identifier. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Role the person holds in this channel. */
    @Enumerated(EnumType.STRING)
    @Column(name = "member_role", nullable = false, length = ENUM_LENGTH)
    private ParticipantRole memberRole;

    /** When the person joined. */
    @Column(name = "joined_at", nullable = false, updatable = false)
    private Instant joinedAt;

    /** When the person left. Null while the membership is active. */
    @Column(name = "left_at")
    private Instant leftAt;

    /**
     * Required by JPA.
     */
    protected ChatChannelMember() {
        // Required by JPA.
    }

    /**
     * Creates an active membership.
     *
     * @param membershipId membership identifier.
     * @param memberChannelId channel identifier.
     * @param memberUserId user identifier.
     * @param role role the person holds in the channel.
     * @param joinTimestamp when the person joined.
     */
    public ChatChannelMember(final UUID membershipId,
                             final UUID memberChannelId,
                             final UUID memberUserId,
                             final ParticipantRole role,
                             final Instant joinTimestamp) {
        this.id = membershipId;
        this.channelId = memberChannelId;
        this.userId = memberUserId;
        this.memberRole = role;
        this.joinedAt = joinTimestamp;
    }

    /**
     * Closes the membership, keeping the row.
     *
     * @param leaveTimestamp when the person left.
     */
    public void markLeft(final Instant leaveTimestamp) {
        this.leftAt = leaveTimestamp;
    }

    /**
     * Returns whether the membership is still active.
     *
     * @return true while the person has not left.
     */
    public boolean isActive() {
        return leftAt == null;
    }

    /**
     * Gets the membership identifier.
     *
     * @return membership identifier.
     */
    public UUID getId() {
        return id;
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
     * Gets the user identifier.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the role the person holds in this channel.
     *
     * @return member role.
     */
    public ParticipantRole getMemberRole() {
        return memberRole;
    }

    /**
     * Gets the join timestamp.
     *
     * @return join timestamp.
     */
    public Instant getJoinedAt() {
        return joinedAt;
    }

    /**
     * Gets the leave timestamp.
     *
     * @return leave timestamp, or null while active.
     */
    public Instant getLeftAt() {
        return leftAt;
    }
}
