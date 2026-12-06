package com.utn.socialnotifications.chat.course.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of a projected membership: one row per course and user.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CourseMembershipProjectionId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Course (cohort) identifier. */
    private UUID courseId;

    /** User identifier. */
    private UUID userId;

    /**
     * Required by JPA.
     */
    public CourseMembershipProjectionId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param membershipCourseId course (cohort) identifier.
     * @param membershipUserId user identifier.
     */
    public CourseMembershipProjectionId(final UUID membershipCourseId, final UUID membershipUserId) {
        this.courseId = membershipCourseId;
        this.userId = membershipUserId;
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

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CourseMembershipProjectionId that)) {
            return false;
        }
        return Objects.equals(courseId, that.courseId) && Objects.equals(userId, that.userId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(courseId, userId);
    }
}
