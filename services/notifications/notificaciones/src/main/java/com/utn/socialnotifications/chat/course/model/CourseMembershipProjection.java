package com.utn.socialnotifications.chat.course.model;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Local read-only copy of one person's link to one course.
 *
 * <p>A person is never removed: leaving the course, or a teacher no longer teaching it, only flips
 * {@code active}. That is what keeps the historical teacher-student link available after a course
 * ends. Only the two course roles live here, not the platform roles.</p>
 */
@Entity
@Table(name = "course_membership_projection")
@IdClass(CourseMembershipProjectionId.class)
@SuppressWarnings("PMD.CommentSize")
public class CourseMembershipProjection {

    /** Enum column length. */
    private static final int ENUM_LENGTH = 20;

    /** Course (cohort) identifier. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** User identifier. */
    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Role the person holds in the course. */
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = ENUM_LENGTH)
    private ParticipantRole role;

    /** True while the link is current; false once the person left or stopped teaching. */
    @Column(name = "active", nullable = false)
    private boolean active;

    /** When the row last changed. Also the ordering token that rejects stale events. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected CourseMembershipProjection() {
        // Required by JPA.
    }

    /**
     * Creates an active membership.
     *
     * @param membershipCourseId course (cohort) identifier.
     * @param membershipUserId user identifier.
     * @param membershipRole role in the course.
     * @param membershipUpdatedAt moment this link was recorded.
     */
    public CourseMembershipProjection(final UUID membershipCourseId, final UUID membershipUserId,
                                      final ParticipantRole membershipRole, final Instant membershipUpdatedAt) {
        this.courseId = membershipCourseId;
        this.userId = membershipUserId;
        this.role = membershipRole;
        this.active = true;
        this.updatedAt = membershipUpdatedAt;
    }

    /**
     * Reactivates the link with the given role, as an enrollment or a new assignment does.
     *
     * @param newRole role in the course.
     * @param changedAt moment this link changed.
     */
    public void activate(final ParticipantRole newRole, final Instant changedAt) {
        this.role = newRole;
        this.active = true;
        this.updatedAt = changedAt;
    }

    /**
     * Closes the link without deleting the row, keeping it as history.
     *
     * @param changedAt moment this link changed.
     */
    public void deactivate(final Instant changedAt) {
        this.active = false;
        this.updatedAt = changedAt;
    }

    /**
     * Gets the course (cohort) identifier.
     *
     * @return course identifier.
     */
    public UUID getCourseId() {
        return courseId;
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
     * Gets the role in the course.
     *
     * @return member role.
     */
    public ParticipantRole getRole() {
        return role;
    }

    /**
     * Returns whether the link is current.
     *
     * @return true while the person belongs to the course.
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Gets the moment this link last changed.
     *
     * @return last update timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
