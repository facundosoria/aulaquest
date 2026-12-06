package com.utn.socialnotifications.notifications.iagovernance.service;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the {@code course_ia_calibration} projection up to date (G02 HU2/6).
 *
 * <p>The row has two halves with different owners: the calendar data belongs to the courses
 * domain, and the calibration state belongs to the AI calibration engine. Each half is refreshed
 * only by its own source — a course event never resets the calibration, and a calibration result
 * never overwrites the start date. Without that split, whichever update arrived last would erase
 * the other half and the preventive scan of T03 would either miss courses or alert about courses
 * that were already approved.
 *
 * <p>A row created by one source before the other has reported is left deliberately incomplete:
 * a course with no start date is ignored by the scan, so an unknown course can never trigger an
 * alert just because its calibration was reported first.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class CourseCalibrationProjectionService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseCalibrationProjectionService.class);

    /** Projection persistence. */
    private final CourseIaCalibrationRepository calibrationRepository;

    /**
     * Creates the projection service.
     *
     * @param calibrations projection persistence.
     */
    public CourseCalibrationProjectionService(final CourseIaCalibrationRepository calibrations) {
        this.calibrationRepository = calibrations;
    }

    /**
     * Refreshes the calendar half of the projection from a course event.
     *
     * @param organizationId organization that owns the course; a course never changes owner.
     * @param courseId affected course.
     * @param projection projected calendar data.
     * @param refreshedAt moment the event was consumed.
     * @return the stored projection.
     */
    @Transactional
    public CourseIaCalibration projectCourse(final UUID organizationId, final UUID courseId,
                                             final CourseProjection projection, final Instant refreshedAt) {
        CourseIaCalibration row = findOrCreate(organizationId, courseId, projection, refreshedAt);
        row.projectCourse(projection, refreshedAt);
        LOGGER.debug("Projected course {} as {} starting at {}", courseId, projection.status(),
                projection.startsAt());
        return calibrationRepository.save(row);
    }

    /**
     * Refreshes the calendar data of a cohort, from {@code COURSE_COHORT_ACTIVATED}.
     *
     * @param organizationId organization that owns the course; a course never changes owner.
     * @param cohortId affected cohort.
     * @param status lifecycle status the event reports.
     * @param startsAt start date published by the academic calendar.
     * @param refreshedAt moment the event was consumed.
     * @return the stored projection.
     */
    @Transactional
    public CourseIaCalibration projectCohortCalendar(final UUID organizationId, final UUID cohortId,
                                                     final ProjectedCourseStatus status,
                                                     final Instant startsAt, final Instant refreshedAt) {
        CourseIaCalibration row = findOrCreate(organizationId, cohortId, CourseProjection.unknown(), refreshedAt);
        row.projectCalendar(status, startsAt, refreshedAt);
        LOGGER.debug("Projected cohort {} as {} starting at {}", cohortId, status, startsAt);
        return calibrationRepository.save(row);
    }

    /**
     * Records the titular docente of a cohort, from {@code PROFESSOR_ASSIGNED}.
     *
     * @param organizationId organization that owns the course; a course never changes owner.
     * @param cohortId affected cohort.
     * @param docenteId docente assigned as titular.
     * @param refreshedAt moment the event was consumed.
     * @return the stored projection.
     */
    @Transactional
    public CourseIaCalibration assignTitular(final UUID organizationId, final UUID cohortId, final UUID docenteId,
                                             final Instant refreshedAt) {
        CourseIaCalibration row = findOrCreate(organizationId, cohortId, CourseProjection.unknown(), refreshedAt);
        row.assignTitular(docenteId, refreshedAt);
        LOGGER.debug("Cohort {} has titular docente {}", cohortId, docenteId);
        return calibrationRepository.save(row);
    }

    /**
     * Records the calibration status reported by the engine, including the docente's approval.
     *
     * @param organizationId organization that owns the course; a course never changes owner.
     * @param courseId affected course.
     * @param status reported calibration status.
     * @param approvingDocenteId docente that approved, required when the status is APROBADA.
     * @param reportedAt moment the status was reported.
     * @return the stored projection.
     */
    @Transactional
    public CourseIaCalibration recordCalibrationStatus(final UUID organizationId, final UUID courseId,
                                                       final CalibrationStatus status,
                                                       final UUID approvingDocenteId, final Instant reportedAt) {
        CourseIaCalibration row = findOrCreate(organizationId, courseId, CourseProjection.unknown(), reportedAt);
        if (status == CalibrationStatus.APROBADA) {
            row.approve(approvingDocenteId, reportedAt);
        } else {
            row.updateCalibrationStatus(status, reportedAt);
        }
        LOGGER.debug("Recorded calibration status {} for course {}", status, courseId);
        return calibrationRepository.save(row);
    }

    /**
     * Records the deviation measured by the periodic re-calibration.
     *
     * <p>The deviation is stored as reported; deciding whether it crosses the tolerated threshold
     * and raising the alert is the job of the deviation processor, not of the projection.
     *
     * @param organizationId organization that owns the course; a course never changes owner.
     * @param courseId affected course.
     * @param deviationScore measured deviation percentage.
     * @param reportedAt moment the evaluator finished its run.
     * @return the stored projection.
     */
    @Transactional
    public CourseIaCalibration recordRecalibrationResult(final UUID organizationId, final UUID courseId,
                                                         final double deviationScore, final Instant reportedAt) {
        CourseIaCalibration row = findOrCreate(organizationId, courseId, CourseProjection.unknown(), reportedAt);
        row.recordDeviation(deviationScore, reportedAt);
        LOGGER.debug("Recorded deviation {} for course {}", deviationScore, courseId);
        return calibrationRepository.save(row);
    }

    /**
     * Reads the projected calibration state of a course of the organization; a course of another
     * organization answers like a missing one.
     *
     * @param organizationId organization of the caller.
     * @param courseId affected course.
     * @return the projection row.
     */
    @Transactional(readOnly = true)
    public CourseIaCalibration findByCourseId(final UUID organizationId, final UUID courseId) {
        return calibrationRepository.findById(courseId)
                .filter(row -> row.getOrganizationId().equals(organizationId))
                .orElseThrow(() -> ApiException.courseCalibrationNotFound(courseId));
    }

    /**
     * Loads the projection of a course, or creates an empty one under the given organization. A course
     * never changes owner: a row that belongs to another organization is answered like a missing
     * course, so a forged event or request can neither read nor change another organization's
     * calibration.
     *
     * @param organizationId organization that owns the course.
     * @param courseId affected course.
     * @param projection calendar data a new row starts with.
     * @param at moment of the update.
     * @return the projection row.
     */
    private CourseIaCalibration findOrCreate(final UUID organizationId, final UUID courseId,
                                             final CourseProjection projection, final Instant at) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        return calibrationRepository.findById(courseId)
                .map(row -> {
                    if (!row.getOrganizationId().equals(organizationId)) {
                        throw ApiException.courseCalibrationNotFound(courseId);
                    }
                    return row;
                })
                .orElseGet(() -> newRow(organizationId, courseId, projection, at));
    }

    /**
     * Builds a fresh projection row with no calibration recorded yet.
     *
     * @param organizationId organization that owns the course.
     * @param courseId affected course.
     * @param projection projected calendar data.
     * @param at moment of the update.
     * @return the new row.
     */
    private static CourseIaCalibration newRow(final UUID organizationId, final UUID courseId,
                                              final CourseProjection projection, final Instant at) {
        return new CourseIaCalibration(organizationId, courseId, CalibrationStatus.NO_CALIBRADA, null, null,
                projection, at);
    }
}
