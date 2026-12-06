package com.utn.socialnotifications.bienestar.port;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the attendance summary owned by Courses.
 */
@SuppressWarnings("PMD.CommentSize")
public interface AttendanceSummaryPort {

    /**
     * Reads the attendance of one student in one course for a date range.
     *
     * @param courseId course cohort identifier.
     * @param organizationId organization that owns the course, sent to Courses with the call.
     * @param studentId student identifier.
     * @param from first day included.
     * @param to last day included.
     * @return summary, or empty when Courses cannot answer.
     */
    Optional<AttendanceSummary> summary(UUID courseId, UUID organizationId, UUID studentId, LocalDate from,
                                        LocalDate to);
}
