package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.CourseMembership;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Client of the Courses microservice (Cursos): what a user is in a course
 * cohort (US-7343 T03), and the cohorts where a student or a professor has
 * a market (US-7382 T01). The real implementation calls Cursos through the
 * API Gateway ({@code GatewayCourseCohortClient}).
 *
 * <p>The three yes/no questions are answered from
 * {@link #findMembership(String, String)}: "not a member" and any role that
 * does not grant the access answer {@code false}. An unavailable Cursos is
 * never turned into {@code false}: its
 * {@code CourseServiceUnavailableException} propagates unchanged.</p>
 */
public interface CourseCohortClient {

    /**
     * Asks Cursos what a user is in a cohort.
     *
     * @param cohortId id of the cohort (the course id of Mercado)
     * @param userId   id of the user
     * @return the membership; {@link CohortMembership#none()} when an id is
     *         blank (no request is made)
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no decision
     */
    CohortMembership findMembership(String cohortId, String userId);

    /**
     * Membership of a user in a cohort, for an organization given by the
     * caller instead of read from the current request. For the listeners and
     * jobs that revalidate an order off-request: the organization is the one
     * stored on the order.
     *
     * @param organizationId organization that owns the cohort and the order
     * @param cohortId id of the cohort
     * @param userId id of the user
     * @return the membership, as {@link #findMembership(String, String)}
     */
    default CohortMembership findMembership(UUID organizationId, String cohortId, String userId) {
        return CourseCallOrganization.runAs(organizationId, () -> findMembership(cohortId, userId));
    }

    /**
     * Validated enrollments of a student, for an organization given by the
     * caller instead of read from the current request.
     *
     * @param organizationId organization that owns the enrollments
     * @param studentId id of the student
     * @return the enrollments, as {@link #listStudentEnrollments(String)}
     */
    default List<StudentCohortEnrollmentResponseDto> listStudentEnrollments(UUID organizationId, String studentId) {
        return CourseCallOrganization.runAs(organizationId, () -> listStudentEnrollments(studentId));
    }

    /**
     * Tells whether a student is enrolled in a course.
     *
     * @param courseId  id of the course
     * @param studentId id of the student
     * @return {@code true} only for a {@code STUDENT} member
     */
    default boolean isStudentEnrolled(String courseId, String studentId) {
        return findMembership(courseId, studentId).access().map(CourseMembership::isEnrolled).orElse(false);
    }

    /**
     * Tells whether a user teaches a course (any staff role).
     *
     * @param userId   id of the user
     * @param courseId id of the course
     * @return {@code true} for {@code GESTOR}, {@code PROFESSOR} and
     *         {@code PROFESSOR_READ_ONLY}
     */
    default boolean isInstructorOfCourse(String userId, String courseId) {
        return findMembership(courseId, userId).access().map(CourseMembership::isInstructor).orElse(false);
    }

    /**
     * Tells whether a user may change the course offer.
     *
     * @param userId   id of the user
     * @param courseId id of the course
     * @return {@code true} for {@code GESTOR} and {@code PROFESSOR} unless
     *         Cursos says {@code can_write=false}
     */
    default boolean hasWriteAccess(String userId, String courseId) {
        return findMembership(courseId, userId).access().map(CourseMembership::hasWriteAccess).orElse(false);
    }

    /**
     * Lists the enrollments of a student that open a market (US-7382 T01).
     * Cursos returns every enrollment of the student, so only those with
     * {@code enrollment_status = VALIDATED} in a cohort with
     * {@code cohort_status = ACTIVE} are kept.
     *
     * @param studentId id of the student
     * @return the validated enrollments in active cohorts; empty when the id
     *         is blank (no request is made)
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no answer
     */
    List<StudentCohortEnrollmentResponseDto> listStudentEnrollments(String studentId);

    /**
     * Lists the active cohorts assigned to a professor, every page of the
     * Cursos listing included (US-7382 T01). Each item carries the
     * {@code professor_role} of the assignment.
     *
     * @param professorId id of the professor
     * @return the active cohorts, unmodifiable; empty when the id is blank
     *         (no request is made)
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no answer for a page: a partial list is never
     *         returned
     */
    List<CourseCohortItemResponseDto> listProfessorCohorts(String professorId);

    /**
     * Asks Cursos the inclusive end date of an active cohort (Task #9331),
     * memoized only within the current HTTP request.
     *
     * @param cohortId id of the cohort (the course id of Mercado)
     * @return the end date; empty when the cohort is missing or not active,
     *         or the id is blank (no request is made)
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no decision, refused the scope, or answered
     *         without a valid end date
     */
    Optional<LocalDate> findCohortEndDate(String cohortId);

    /**
     * Lists the active, validated students of a cohort with their display
     * name, every page of the Cursos listing included (US-9479 T02 /
     * Task-9560, US-9478 T04 / Task-9557).
     *
     * <p>{@link CohortStudentRoster#available()} is {@code false} only for an
     * implementation that has no list to give. A Cursos that does not answer
     * is never turned into an empty or partial roster: it raises
     * {@code CourseServiceUnavailableException}.</p>
     *
     * <p>The organization is part of the key under which a roster is kept
     * between requests; it is not sent to Cursos, whose contract for it is
     * not settled.</p>
     *
     * @param organizationId organization of the course the roster belongs to
     * @param courseId id of the cohort (course id of Mercado)
     * @return the validated students; an available, empty roster when the id
     *         is blank (no request is made)
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no answer for a page: a partial list is never
     *         returned
     */
    CohortStudentRoster listCohortStudents(UUID organizationId, String courseId);
}
