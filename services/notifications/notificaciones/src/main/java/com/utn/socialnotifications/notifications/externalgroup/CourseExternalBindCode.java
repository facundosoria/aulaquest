package com.utn.socialnotifications.notifications.externalgroup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One-time code that binds the faculty bot to a professor's Telegram group.
 */
@Entity
@Table(name = "course_external_bind_code")
public class CourseExternalBindCode {

    /** SHA-256 hex length. */
    public static final int HASH_LENGTH = 64;

    /** Row identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Course the group will be attached to. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Professor who asked for the code. */
    @Column(name = "professor_user_id", nullable = false, updatable = false)
    private UUID professorUserId;

    /** Hash of the startgroup code. The raw code is never stored. */
    @Column(name = "code_hash", nullable = false, length = HASH_LENGTH)
    private String codeHash;

    /** Moment after which the code must be ignored. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Moment the code was consumed or replaced. Null while it can still be used. */
    @Column(name = "used_at")
    private Instant usedAt;

    /**
     * Required by JPA.
     */
    protected CourseExternalBindCode() {
        // Required by JPA.
    }

    /**
     * Creates an unused code.
     * @param rowId row identifier.
     * @param course course identifier.
     * @param professor professor identifier.
     * @param hash SHA-256 hex of the raw code.
     * @param expires expiry.
     */
    public CourseExternalBindCode(final UUID rowId, final UUID course, final UUID professor,
                                  final String hash, final Instant expires) {
        this.id = rowId;
        this.courseId = course;
        this.professorUserId = professor;
        this.codeHash = hash;
        this.expiresAt = expires;
    }

    /**
     * Gets the course this code binds.
     *
     * @return course identifier.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the professor who asked for the code.
     *
     * @return professor identifier.
     */
    public UUID getProfessorUserId() {
        return professorUserId;
    }

    /**
     * Gets the stored hash.
     *
     * @return SHA-256 hex of the raw code.
     */
    public String getCodeHash() {
        return codeHash;
    }

    /**
     * Gets the expiry.
     *
     * @return moment the code stops being accepted.
     */
    public Instant getExpiresAt() {
        return expiresAt;
    }

    /**
     * Gets the moment the code was consumed.
     *
     * @return that moment, or null while the code can still be used.
     */
    public Instant getUsedAt() {
        return usedAt;
    }

    /**
     * Reports whether the code can still bind a group.
     *
     * @return true when it has not been consumed or replaced.
     */
    public boolean isUnused() {
        return usedAt == null;
    }

    /**
     * Marks the code so it cannot bind another group.
     *
     * @param when moment it was consumed or replaced.
     */
    public void markUsed(final Instant when) {
        this.usedAt = when;
    }
}
