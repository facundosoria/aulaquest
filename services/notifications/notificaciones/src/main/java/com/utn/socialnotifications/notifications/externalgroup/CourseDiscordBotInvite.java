package com.utn.socialnotifications.notifications.externalgroup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One-time OAuth state that binds the faculty Discord bot to a course guild.
 */
@Entity
@Table(name = "course_discord_bot_invite")
public class CourseDiscordBotInvite {

    /** SHA-256 hex length. */
    public static final int HASH_LENGTH = 64;

    /** Row identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Course the guild will be attached to. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Professor who asked for the invite. */
    @Column(name = "professor_user_id", nullable = false, updatable = false)
    private UUID professorUserId;

    /** Hash of the OAuth state. The raw state is never stored. */
    @Column(name = "state_hash", nullable = false, length = HASH_LENGTH)
    private String stateHash;

    /** Moment after which the state must be ignored. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Moment the state was consumed or replaced. Null while it can still be used. */
    @Column(name = "used_at")
    private Instant usedAt;

    /**
     * Required by JPA.
     */
    protected CourseDiscordBotInvite() {
        // Required by JPA.
    }

    /**
     * Creates an unused invite state.
     *
     * @param rowId row identifier.
     * @param course course identifier.
     * @param professor professor identifier.
     * @param hash SHA-256 hex of the raw state.
     * @param expires expiry.
     */
    public CourseDiscordBotInvite(final UUID rowId, final UUID course, final UUID professor,
                                  final String hash, final Instant expires) {
        this.id = rowId;
        this.courseId = course;
        this.professorUserId = professor;
        this.stateHash = hash;
        this.expiresAt = expires;
    }

    /**
     * Gets the course this invite binds.
     *
     * @return course identifier.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the professor who asked for the invite.
     *
     * @return professor identifier.
     */
    public UUID getProfessorUserId() {
        return professorUserId;
    }

    /**
     * Gets the stored hash.
     *
     * @return SHA-256 hex of the raw state.
     */
    public String getStateHash() {
        return stateHash;
    }

    /**
     * Gets the expiry.
     *
     * @return moment the state stops being accepted.
     */
    public Instant getExpiresAt() {
        return expiresAt;
    }

    /**
     * Gets the moment the state was consumed.
     *
     * @return that moment, or null while the state can still be used.
     */
    public Instant getUsedAt() {
        return usedAt;
    }

    /**
     * Reports whether the state can still bind a guild.
     *
     * @return true when it has not been consumed or replaced.
     */
    public boolean isUnused() {
        return usedAt == null;
    }

    /**
     * Marks the state so it cannot bind another guild.
     *
     * @param when moment it was consumed or replaced.
     */
    public void markUsed(final Instant when) {
        this.usedAt = when;
    }
}
