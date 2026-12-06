package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import java.time.OffsetDateTime;

// Checkstyle JavadocType requires one @param per record component, which
// exceeds PMD CommentSize's six-line limit; suppressed for consistency.
/**
 * A student roster change in a course cohort from T02 events.
 *
 * @param courseId course or cohort identifier
 * @param studentId student identifier
 * @param enrolledAt when the enrollment or unenrollment happened
 * @param action whether the student is enrolled or unenrolled
 */
@SuppressWarnings("PMD.CommentSize")
public record RosterEnrollment(
        String courseId,
        String studentId,
        OffsetDateTime enrolledAt,
        RosterAction action
) {
}
