package com.utn.socialnotifications.notifications.iagovernance.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The slice of the academic calendar this service projects locally, so the preventive scan of T03
 * can run without a synchronous call to the courses service.
 *
 * <p>This service is not the owner of any of these fields: they are only ever written from consumed
 * events.
 *
 * @param status lifecycle status of the course.
 * @param startsAt start date published by the academic calendar; null when not loaded yet.
 * @param titularDocenteId docente titular of the course; null when unknown.
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseProjection(ProjectedCourseStatus status, Instant startsAt, UUID titularDocenteId) {

    /**
     * Validates the projection.
     *
     * @param status lifecycle status.
     * @param startsAt start date.
     * @param titularDocenteId docente titular.
     */
    public CourseProjection {
        Objects.requireNonNull(status, "courseStatus must not be null");
    }

    /**
     * Placeholder used when the calibration engine reports on a course the calendar has not
     * announced yet. A projection without a start date is ignored by the preventive scan, so an
     * unknown course can never raise an alert on its own.
     *
     * @return an empty projection in draft state.
     */
    public static CourseProjection unknown() {
        return new CourseProjection(ProjectedCourseStatus.DRAFT, null, null);
    }
}
