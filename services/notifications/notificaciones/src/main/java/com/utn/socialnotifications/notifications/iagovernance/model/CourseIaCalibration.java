package com.utn.socialnotifications.notifications.iagovernance.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Local projection of a course's AI-calibration state and of the calendar data the preventive job
 * needs (G02, T01).
 *
 * <p>Maps to table {@code course_ia_calibration} created by migration
 * {@code V17__ia_governance_alerts.sql}. This service does not own the course lifecycle nor the
 * calibration engine: rows are written only from consumed events, never from local business logic.
 * The projection exists so the daily job of T03 can answer "which draft courses start within the
 * window without an approved calibration?" without a synchronous call to another service, which
 * would put the fan-out budget at risk.
 *
 * <p>Business rule: an {@link CalibrationStatus#APROBADA} calibration always carries who approved
 * it and when.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "course_ia_calibration")
public class CourseIaCalibration {

    /** Message used when a refresh timestamp is missing. */
    private static final String REFRESHED_AT_REQUIRED = "refreshedAt must not be null";

    /** Affected course or comision; also the business key of the projection. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Organization that owns the course; fixed when the row is first projected. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Calibration status of the course. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private CalibrationStatus status;

    /** Last deviation percentage reported by the periodic re-calibration. */
    @Column(name = "last_deviation_score")
    private Double lastDeviationScore;

    /** Moment the docente approved the calibration; null while unapproved. */
    @Column(name = "approved_at")
    private Instant approvedAt;

    /** Docente that approved the calibration; null while unapproved. */
    @Column(name = "approved_by_docente_id")
    private UUID approvedByDocenteId;

    /** Projected lifecycle status of the course. */
    @Enumerated(EnumType.STRING)
    @Column(name = "course_status", nullable = false)
    private ProjectedCourseStatus courseStatus;

    /** Projected start date of the course, from the academic calendar. */
    @Column(name = "starts_at")
    private Instant startsAt;

    /** Docente titular of the course, the primary recipient of governance alerts. */
    @Column(name = "titular_docente_id")
    private UUID titularDocenteId;

    /** Last time the projection was refreshed from an event. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected CourseIaCalibration() {
        // Required by JPA.
    }

    /**
     * Creates a projection row owned by an organization.
     *
     * @param owner organization that owns the course.
     * @param course affected course.
     * @param calibrationStatus calibration status.
     * @param deviationScore last reported deviation percentage.
     * @param approval who approved the calibration and when; null while unapproved.
     * @param projection projected calendar data of the course.
     * @param updatedTimestamp last projection refresh.
     */
    public CourseIaCalibration(final UUID owner,
                               final UUID course,
                               final CalibrationStatus calibrationStatus,
                               final Double deviationScore,
                               final CalibrationApproval approval,
                               final CourseProjection projection,
                               final Instant updatedTimestamp) {
        Objects.requireNonNull(projection, "courseProjection must not be null");
        this.organizationId = Objects.requireNonNull(owner, "organizationId must not be null");
        this.courseId = Objects.requireNonNull(course, "courseId must not be null");
        this.status = Objects.requireNonNull(calibrationStatus, "status must not be null");
        this.courseStatus = projection.status();
        this.updatedAt = Objects.requireNonNull(updatedTimestamp, "updatedAt must not be null");
        this.lastDeviationScore = requireNonNegative(deviationScore);
        this.startsAt = projection.startsAt();
        this.titularDocenteId = projection.titularDocenteId();
        if (approval != null) {
            this.approvedAt = approval.approvedAt();
            this.approvedByDocenteId = approval.docenteId();
        }
        requireApprovalData(calibrationStatus, approval);
    }

    /**
     * Validates that an approved calibration records who approved it and when.
     *
     * @param calibrationStatus calibration status.
     * @param approval recorded approval, or null.
     */
    private static void requireApprovalData(final CalibrationStatus calibrationStatus,
                                            final CalibrationApproval approval) {
        if (calibrationStatus == CalibrationStatus.APROBADA && approval == null) {
            throw new IllegalArgumentException(
                    "an APROBADA calibration requires both approvedAt and approvedByDocenteId");
        }
    }

    /**
     * Validates that a reported deviation is not negative.
     *
     * @param deviationScore reported deviation percentage.
     * @return the validated score, possibly null.
     */
    private static Double requireNonNegative(final Double deviationScore) {
        if (deviationScore != null && deviationScore < 0) {
            throw new IllegalArgumentException("lastDeviationScore must not be negative");
        }
        return deviationScore;
    }

    /**
     * Records the docente's approval of the calibration.
     *
     * @param docenteId docente that approved the calibration.
     * @param approvalTimestamp moment of the approval.
     */
    public void approve(final UUID docenteId, final Instant approvalTimestamp) {
        this.approvedByDocenteId = Objects.requireNonNull(docenteId, "approvedByDocenteId must not be null");
        this.approvedAt = Objects.requireNonNull(approvalTimestamp, "approvedAt must not be null");
        this.status = CalibrationStatus.APROBADA;
        this.updatedAt = approvalTimestamp;
    }

    /**
     * Records the deviation reported by the periodic re-calibration.
     *
     * <p>Recording a deviation never changes the approval: a course keeps its approved calibration
     * until the engine says otherwise.
     *
     * @param deviationScore reported deviation percentage.
     * @param reportedAt moment the evaluator finished its run.
     */
    public void recordDeviation(final double deviationScore, final Instant reportedAt) {
        this.lastDeviationScore = requireNonNegative(deviationScore);
        this.updatedAt = Objects.requireNonNull(reportedAt, "reportedAt must not be null");
    }

    /**
     * Refreshes only the calendar data of the cohort, preserving whoever is known to be its titular.
     *
     * <p>Used by {@code COURSE_COHORT_ACTIVATED}, which carries the cohort's dates but not its
     * professor: the courses domain publishes the assignment as its own separate event.
     *
     * @param projectedStatus lifecycle status the event reports.
     * @param cohortStartsAt start date published by the academic calendar.
     * @param refreshedAt moment the event was consumed.
     */
    public void projectCalendar(final ProjectedCourseStatus projectedStatus, final Instant cohortStartsAt,
                                final Instant refreshedAt) {
        this.courseStatus = Objects.requireNonNull(projectedStatus, "courseStatus must not be null");
        this.startsAt = cohortStartsAt;
        this.updatedAt = Objects.requireNonNull(refreshedAt, REFRESHED_AT_REQUIRED);
    }

    /**
     * Records who the titular docente of the cohort is, preserving its calendar data.
     *
     * <p>Used by {@code PROFESSOR_ASSIGNED}, which carries the professor but not the dates.
     *
     * @param docenteId docente assigned as titular.
     * @param refreshedAt moment the event was consumed.
     */
    public void assignTitular(final UUID docenteId, final Instant refreshedAt) {
        this.titularDocenteId = Objects.requireNonNull(docenteId, "titularDocenteId must not be null");
        this.updatedAt = Objects.requireNonNull(refreshedAt, REFRESHED_AT_REQUIRED);
    }

    /**
     * Replaces the whole calendar half of the projection in one call.
     *
     * <p>Kept for the paths that know every field at once, such as the internal HTTP intake. The
     * event-driven paths use {@link #projectCalendar} and {@link #assignTitular} instead, because
     * each course event carries only half of this data and must not erase the other half.
     *
     * @param projection projected calendar data.
     * @param refreshedAt moment of the update.
     */
    public void projectCourse(final CourseProjection projection, final Instant refreshedAt) {
        Objects.requireNonNull(projection, "courseProjection must not be null");
        this.courseStatus = projection.status();
        this.startsAt = projection.startsAt();
        this.titularDocenteId = projection.titularDocenteId();
        this.updatedAt = Objects.requireNonNull(refreshedAt, REFRESHED_AT_REQUIRED);
    }

    /**
     * Refreshes the calibration half of the projection to a non-approved status.
     *
     * <p>Approval goes through {@link #approve(UUID, Instant)} instead, because an approved
     * calibration must always record who approved it and when. Moving away from APROBADA clears
     * the recorded approval so the row never claims an approval that no longer holds.
     *
     * @param calibrationStatus new calibration status, never APROBADA.
     * @param refreshedAt moment the update was received.
     */
    @SuppressWarnings("PMD.NullAssignment") // Clearing the approval is the point: absence is the correct state here.
    public void updateCalibrationStatus(final CalibrationStatus calibrationStatus, final Instant refreshedAt) {
        Objects.requireNonNull(calibrationStatus, "status must not be null");
        if (calibrationStatus == CalibrationStatus.APROBADA) {
            throw new IllegalArgumentException("use approve(docenteId, approvedAt) to approve a calibration");
        }
        this.status = calibrationStatus;
        this.approvedAt = null;
        this.approvedByDocenteId = null;
        this.updatedAt = Objects.requireNonNull(refreshedAt, REFRESHED_AT_REQUIRED);
    }

    /**
     * Tells whether the calibration is approved, which suppresses the preventive alert (CA2 of the
     * BDD scenarios).
     *
     * @return true when the calibration is approved.
     */
    public boolean isApproved() {
        return status == CalibrationStatus.APROBADA;
    }

    /**
     * Tells whether the course is still in draft.
     *
     * @return true when the course has not started yet.
     */
    public boolean isDraft() {
        return courseStatus == ProjectedCourseStatus.DRAFT;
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
     * Gets the affected course.
     *
     * @return affected course.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the calibration status.
     *
     * @return calibration status.
     */
    public CalibrationStatus getStatus() {
        return status;
    }

    /**
     * Gets the last reported deviation percentage.
     *
     * @return last deviation percentage, or null when none was reported.
     */
    public Double getLastDeviationScore() {
        return lastDeviationScore;
    }

    /**
     * Gets the approval timestamp.
     *
     * @return approval timestamp, or null while unapproved.
     */
    public Instant getApprovedAt() {
        return approvedAt;
    }

    /**
     * Gets the approving docente.
     *
     * @return approving docente, or null while unapproved.
     */
    public UUID getApprovedByDocenteId() {
        return approvedByDocenteId;
    }

    /**
     * Gets the projected course lifecycle status.
     *
     * @return projected course status.
     */
    public ProjectedCourseStatus getCourseStatus() {
        return courseStatus;
    }

    /**
     * Gets the projected start date of the course.
     *
     * @return start date, or null when the calendar has not published it yet.
     */
    public Instant getStartsAt() {
        return startsAt;
    }

    /**
     * Gets the docente titular of the course.
     *
     * @return docente titular, or null when unknown.
     */
    public UUID getTitularDocenteId() {
        return titularDocenteId;
    }

    /**
     * Gets the last projection refresh.
     *
     * @return last refresh timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
