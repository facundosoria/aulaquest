package com.utn.socialnotifications.chat.course.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Local read-only copy of one course's state.
 *
 * <p>Fed only by the courses.lifecycle consumer; the rest of the chat module reads it and never
 * writes it. {@code courseId} is the cohort identifier (decision D4).</p>
 */
@Entity
@Table(name = "course_projection")
@SuppressWarnings("PMD.CommentSize")
public class CourseProjection {

    /** Enum column length. */
    private static final int ENUM_LENGTH = 20;

    /** Display name column length. */
    private static final int NAME_LENGTH = 200;

    /** Cohort or commission name length. */
    private static final int COHORT_NAME_LENGTH = 100;

    /** Course (cohort) identifier. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Normalized state of the course. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = ENUM_LENGTH)
    private CourseStatus status;

    /** Organization that owns the course; it never changes once projected. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** When the row last changed. Also the ordering token that rejects stale events. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Visible course name, when a courses event carried one. */
    @Column(name = "display_name", length = NAME_LENGTH)
    private String displayName;

    /** Moment of the event that set {@link #displayName}. Older names do not replace it. */
    @Column(name = "display_name_at")
    private Instant displayNameAt;

    /** Parent or base course/subject identifier, when the cohort belongs to a parent course. */
    @Column(name = "parent_course_id")
    private UUID parentCourseId;

    /** Visible cohort or commission name/number (e.g. 'Grupo 1', 'Comisión 2K1'). */
    @Column(name = "cohort_name", length = COHORT_NAME_LENGTH)
    private String cohortName;

    /**
     * Required by JPA.
     */
    protected CourseProjection() {
        // Required by JPA.
    }

    /**
     * Creates the projection of a course.
     *
     * @param projectionCourseId course (cohort) identifier.
     * @param projectionOrganizationId organization that owns the course.
     * @param projectionStatus normalized state.
     * @param projectionUpdatedAt moment this state was recorded.
     */
    public CourseProjection(final UUID projectionCourseId, final UUID projectionOrganizationId,
                            final CourseStatus projectionStatus, final Instant projectionUpdatedAt) {
        this(projectionCourseId, projectionOrganizationId, projectionStatus, projectionUpdatedAt, null, null);
    }

    /**
     * Creates the projection of a course with parent course and cohort/commission name.
     *
     * @param projectionCourseId course (cohort) identifier.
     * @param projectionOrganizationId organization that owns the course.
     * @param projectionStatus normalized state.
     * @param projectionUpdatedAt moment this state was recorded.
     * @param projectionParentCourseId parent course/subject identifier.
     * @param projectionCohortName visible cohort or commission name.
     */
    public CourseProjection(final UUID projectionCourseId, final UUID projectionOrganizationId,
                            final CourseStatus projectionStatus, final Instant projectionUpdatedAt,
                            final UUID projectionParentCourseId, final String projectionCohortName) {
        this.courseId = projectionCourseId;
        this.organizationId = java.util.Objects.requireNonNull(projectionOrganizationId, "organizationId");
        this.status = projectionStatus;
        this.updatedAt = projectionUpdatedAt;
        this.parentCourseId = projectionParentCourseId;
        this.cohortName = projectionCohortName;
    }

    /**
     * Records a new state, moving the ordering token forward.
     *
     * @param newStatus normalized state.
     * @param changedAt moment this state was recorded.
     */
    public void refresh(final CourseStatus newStatus, final Instant changedAt) {
        this.status = newStatus;
        this.updatedAt = changedAt;
    }

    /**
     * Stores the visible name when the event is not older than the name already kept.
     *
     * @param name visible name; blank values are ignored.
     * @param namedAt moment the event that carried the name was produced.
     */
    public void rememberName(final String name, final Instant namedAt) {
        if (name == null || name.isBlank() || namedAt == null) {
            return;
        }
        if (displayNameAt != null && namedAt.isBefore(displayNameAt)) {
            return;
        }
        this.displayName = name.trim();
        this.displayNameAt = namedAt;
    }

    /**
     * Stores the parent course identifier when provided.
     *
     * @param parentId parent course identifier.
     */
    public void rememberParentCourse(final UUID parentId) {
        if (parentId != null) {
            this.parentCourseId = parentId;
        }
    }

    /**
     * Stores the cohort or commission name when provided.
     *
     * @param name cohort/commission name.
     */
    public void rememberCohortName(final String name) {
        if (name != null && !name.isBlank()) {
            this.cohortName = name.trim();
        }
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
     * Gets the organization that owns the course.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets the normalized state.
     *
     * @return course status.
     */
    public CourseStatus getStatus() {
        return status;
    }

    /**
     * Gets the moment this state was recorded.
     *
     * @return last update timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Gets the visible name, or null when no courses event carried one.
     *
     * @return display name.
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * Gets the parent course identifier.
     *
     * @return parent course identifier, or null.
     */
    public UUID getParentCourseId() {
        return parentCourseId;
    }

    /**
     * Gets the visible cohort or commission name.
     *
     * @return cohort name, or null.
     */
    public String getCohortName() {
        return cohortName;
    }
}
