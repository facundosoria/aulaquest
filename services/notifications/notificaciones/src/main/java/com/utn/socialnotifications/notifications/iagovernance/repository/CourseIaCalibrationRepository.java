package com.utn.socialnotifications.notifications.iagovernance.repository;

import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence of the local course calibration projection (G02 HU2/6).
 */
@SuppressWarnings("PMD.CommentSize")
public interface CourseIaCalibrationRepository extends JpaRepository<CourseIaCalibration, UUID> {

    /**
     * Finds the draft courses that start inside the scan window and whose calibration is not
     * approved yet.
     *
     * <p>Courses without a start date are excluded on purpose: the story asks to validate that the
     * start date is loaded in the academic calendar, and a course without one cannot be measured
     * against the window.
     *
     * <p>Courses whose start date already passed are excluded too. The rule speaks of the days that
     * remain until the start, and nothing remains once the course began: such a row is either a
     * stale draft nobody archived or a calendar error, and alerting about it would be noise. This
     * also keeps a fresh deployment quiet, because the projection replays the whole history of the
     * courses topic the first time it runs.
     *
     * @param floor lower bound: the moment the scan runs.
     * @param limit upper bound of the scan window.
     * @return the courses that may need a preventive alert, earliest start first.
     */
    @Query("SELECT c FROM CourseIaCalibration c "
            + "WHERE c.courseStatus = com.utn.socialnotifications.notifications.iagovernance.model."
            + "ProjectedCourseStatus.DRAFT "
            + "AND c.status <> com.utn.socialnotifications.notifications.iagovernance.model."
            + "CalibrationStatus.APROBADA "
            + "AND c.startsAt IS NOT NULL AND c.startsAt >= :floor AND c.startsAt <= :limit "
            + "ORDER BY c.startsAt ASC")
    List<CourseIaCalibration> findUncalibratedDraftsStartingBefore(@Param("floor") Instant floor,
                                                                  @Param("limit") Instant limit);
}
