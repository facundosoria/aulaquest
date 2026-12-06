package com.utn.socialnotifications.notifications.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Local projection entity tracking the onboarding, profile, and active status of students.
 */
@Entity
@Table(name = "student_profile_status")
@SuppressWarnings("PMD.CommentSize")
public class StudentProfileStatus {

    /** Primary key student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Organization the student belongs to, taken from the event that projected the row. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Timestamp of the first login or registration. */
    @Column(name = "first_login_at")
    private Instant firstLoginAt;

    /** Indicates whether the student has completed their profile. */
    @Column(name = "profile_completed", nullable = false)
    private boolean profileCompleted;

    /** Timestamp when the guided tour was completed. */
    @Column(name = "tour_completed_at")
    private Instant tourCompletedAt;

    /** Indicates whether the student account is currently active. */
    @Column(name = "active", nullable = false)
    private boolean active;

    /** Timestamp of the last projection update. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Default constructor required by JPA.
     */
    protected StudentProfileStatus() {
        // Required by JPA.
    }

    /**
     * Creates a new student profile status projection.
     *
     * @param targetStudentId student UUID.
     * @param owningOrganizationId organization the student belongs to.
     * @param loginTimestamp first login or registration timestamp.
     * @param isProfileDone profile completed flag.
     * @param tourDoneTimestamp tour completed timestamp.
     * @param isActive active status flag.
     * @param updateTimestamp update timestamp.
     */
    public StudentProfileStatus(final UUID targetStudentId,
                                final UUID owningOrganizationId,
                                final Instant loginTimestamp,
                                final boolean isProfileDone,
                                final Instant tourDoneTimestamp,
                                final boolean isActive,
                                final Instant updateTimestamp) {
        this.studentId = Objects.requireNonNull(targetStudentId, "targetStudentId must not be null");
        this.organizationId = Objects.requireNonNull(owningOrganizationId, "organizationId must not be null");
        this.firstLoginAt = loginTimestamp;
        this.profileCompleted = isProfileDone;
        this.tourCompletedAt = tourDoneTimestamp;
        this.active = isActive;
        this.updatedAt = Objects.requireNonNull(updateTimestamp, "updateTimestamp must not be null");
    }

    /**
     * Marks the profile as completed.
     *
     * @param completedTimestamp completion timestamp.
     */
    public final void markProfileCompleted(final Instant completedTimestamp) {
        this.profileCompleted = true;
        this.updatedAt = Objects.requireNonNull(completedTimestamp, "completedTimestamp must not be null");
    }

    /**
     * Marks the guided tour as completed.
     *
     * @param completedTimestamp completion timestamp.
     */
    public final void markTourCompleted(final Instant completedTimestamp) {
        this.tourCompletedAt = completedTimestamp;
        this.updatedAt = Objects.requireNonNull(completedTimestamp, "completedTimestamp must not be null");
    }

    /**
     * Deactivates the student account.
     *
     * @param deactivationTimestamp timestamp of deactivation.
     */
    public final void deactivate(final Instant deactivationTimestamp) {
        this.active = false;
        this.updatedAt = Objects.requireNonNull(deactivationTimestamp, "deactivationTimestamp must not be null");
    }

    /**
     * Gets student identifier.
     *
     * @return student UUID.
     */
    public UUID getStudentId() {
        return studentId;
    }

    /**
     * Gets the organization the student belongs to.
     *
     * @return organization UUID.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets first login or registration timestamp.
     *
     * @return instant or null.
     */
    public Instant getFirstLoginAt() {
        return firstLoginAt;
    }

    /**
     * Checks if profile is completed.
     *
     * @return true if completed, false otherwise.
     */
    public boolean isProfileCompleted() {
        return profileCompleted;
    }

    /**
     * Gets tour completed timestamp.
     *
     * @return instant or null.
     */
    public Instant getTourCompletedAt() {
        return tourCompletedAt;
    }

    /**
     * Checks if student is active.
     *
     * @return true if active, false otherwise.
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Gets last update timestamp.
     *
     * @return instant.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public final boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        final StudentProfileStatus that = (StudentProfileStatus) other;
        return Objects.equals(studentId, that.studentId);
    }

    @Override
    public final int hashCode() {
        return Objects.hashCode(studentId);
    }

    @Override
    public final String toString() {
        return "StudentProfileStatus{studentId=" + studentId
                + ", profileCompleted=" + profileCompleted
                + ", tourCompletedAt=" + tourCompletedAt
                + ", active=" + active + '}';
    }
}
