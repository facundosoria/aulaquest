package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingWeeklyActivity;
import com.utn.socialnotifications.bienestar.model.WellbeingWeeklyActivityId;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the weekly activity of a student in a course.
 */
@SuppressWarnings("PMD.CommentSize")
public interface WellbeingWeeklyActivityRepository
        extends JpaRepository<WellbeingWeeklyActivity, WellbeingWeeklyActivityId> {

    /**
     * Finds one week of activity.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param weekStart Monday of the week.
     * @return the row when it exists.
     */
    Optional<WellbeingWeeklyActivity> findByStudentIdAndCourseIdAndWeekStart(UUID studentId, UUID courseId,
                                                                             LocalDate weekStart);

    /**
     * Finds the activity rows of a student in a course from a week onwards, newest first.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param fromWeek first Monday included.
     * @return activity rows, newest first.
     */
    List<WellbeingWeeklyActivity> findByStudentIdAndCourseIdAndWeekStartGreaterThanEqualOrderByWeekStartDesc(
            UUID studentId, UUID courseId, LocalDate fromWeek);
}
