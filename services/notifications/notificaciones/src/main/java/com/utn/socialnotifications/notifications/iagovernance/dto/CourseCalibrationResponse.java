package com.utn.socialnotifications.notifications.iagovernance.dto;

import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Projected calibration state of a course (G02 HU2/6).
 *
 * <p>Serves the {@code GET /api/admin/courses/{courseId}/calibration-status} contract of the story.
 *
 * @param courseId affected course.
 * @param status calibration status.
 * @param lastDeviationScore last measured deviation percentage.
 * @param approvedAt moment the calibration was approved.
 * @param approvedByDocenteId docente that approved the calibration.
 * @param courseStatus projected course lifecycle status.
 * @param startsAt projected start date.
 * @param titularDocenteId docente titular of the course.
 * @param updatedAt last projection refresh.
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseCalibrationResponse(
        UUID courseId,
        CalibrationStatus status,
        Double lastDeviationScore,
        Instant approvedAt,
        UUID approvedByDocenteId,
        ProjectedCourseStatus courseStatus,
        Instant startsAt,
        UUID titularDocenteId,
        Instant updatedAt) {

    /**
     * Maps a projection row to its API representation.
     *
     * @param calibration projection row.
     * @return the response.
     */
    public static CourseCalibrationResponse from(final CourseIaCalibration calibration) {
        return new CourseCalibrationResponse(
                calibration.getCourseId(),
                calibration.getStatus(),
                calibration.getLastDeviationScore(),
                calibration.getApprovedAt(),
                calibration.getApprovedByDocenteId(),
                calibration.getCourseStatus(),
                calibration.getStartsAt(),
                calibration.getTitularDocenteId(),
                calibration.getUpdatedAt());
    }
}
