package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Access gate of the student order routes: the listing, the detail, the
 * cancellation and the owner's status stream. The student and the course
 * ids, an enabled course market, then a student of the course.
 *
 * <p>It replaces the open history of US-1038 CA2: a student whose
 * membership was revoked, or whose cohort is no longer active, no longer
 * reads nor cancels the orders of that course.</p>
 *
 * <p>The Cursos client memoizes the membership of a cohort and user for the
 * whole request, so the two checks make one remote call.</p>
 */
@Component
@RequiredArgsConstructor
public class StudentOrderAccessGate {

    /** Logger of the denials. */
    private static final Logger LOGGER = LoggerFactory.getLogger(StudentOrderAccessGate.class);

    /** Course market availability. */
    private final CourseMarketAvailabilityService market;

    /** Cursos membership authorization. */
    private final CourseMembershipService memberships;

    /**
     * Requires the student and course ids, the course market enabled and a
     * student of the course.
     *
     * @param courseId course of the order or of the listing
     * @param studentId validated gateway identity
     * @throws StudentNotEnrolledException when an id is missing or the user
     *         is not a student of the course
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException
     *         when the cohort is not active
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no decision
     */
    public void require(String courseId, String studentId) {
        if (courseId == null || courseId.isBlank() || studentId == null || studentId.isBlank()) {
            LOGGER.warn("Access denied: no student or course id for the orders of course {}", courseId);
            throw new StudentNotEnrolledException(studentId, courseId);
        }
        market.requireEnabled(courseId, studentId);
        memberships.requireStudent(courseId, studentId);
    }
}
