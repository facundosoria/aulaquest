package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;

import java.util.Set;

/**
 * Service that guards operations by the membership of the user in a course
 * cohort, as Cursos reports it (US-7369 T01).
 *
 * <p>It only checks the role and the {@code can_read} and {@code can_write}
 * flags. Whether the cohort market is enabled is checked by
 * {@link CourseMarketAvailabilityService}; both read the same membership,
 * which the Cursos client keeps per request.</p>
 */
public interface CourseMembershipService {

    /**
     * Requires the user to be a student of the cohort who may read it:
     * {@code role = STUDENT} and {@code can_read = true}.
     *
     * <p>A missing or blank id is denied before calling Cursos.</p>
     *
     * @param courseId identifier of the course cohort
     * @param userId   identifier of the student
     * @throws ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException
     *         when the user is not a member, has another role or may not
     *         read the cohort
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no decision
     */
    void requireStudent(String courseId, String userId);

    /**
     * Requires the user to be a professor of the cohort with the given
     * access. {@code READ} needs {@code PROFESSOR} or
     * {@code PROFESSOR_READ_ONLY} with {@code can_read = true};
     * {@code WRITE} also needs {@code PROFESSOR} with
     * {@code can_write = true}. {@code GESTOR} is always denied.
     *
     * <p>A missing or blank id is denied before calling Cursos.</p>
     *
     * @param courseId identifier of the course cohort
     * @param userId   identifier of the professor
     * @param level    access the operation needs
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException
     *         when the user does not teach the cohort or may not read it
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException
     *         when the professor may read the cohort but {@code WRITE} is
     *         required and not granted
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no decision
     */
    void requireProfessor(String courseId, String userId, CourseAccessLevel level);

    /**
     * Requires the user to be auction staff of the cohort with the given access
     * (DEC-037). It follows {@link #requireProfessor} and also treats {@code GESTOR}
     * as a professor; {@code WRITE} needs an explicit {@code can_write = true}. The
     * membership role must match the gateway role: {@code GESTOR} needs the
     * {@code GESTOR} role, and {@code PROFESSOR} or {@code PROFESSOR_READ_ONLY} the
     * {@code PROFESSOR} role; a mismatch is denied as not assigned. It is
     * {@link #requireCourseStaff} under its auction name.
     *
     * @param courseId identifier of the course cohort
     * @param userId   identifier of the professor or manager
     * @param level    access the operation needs
     * @param roles    authenticated gateway roles of the user
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException
     *         when the user is not staff of the cohort, may not read it or holds a
     *         membership role the gateway roles do not match
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException
     *         when the user may read the cohort but {@code WRITE} is required and
     *         not granted
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no decision
     */
    void requireAuctionStaff(String courseId, String userId, CourseAccessLevel level, Set<UserRole> roles);

    /**
     * Requires the user to be staff of the cohort with the given access,
     * where a {@code GESTOR} acts as a professor of the cohorts it manages:
     * the catalog management and goal routes, whose permissions the
     * {@code GESTOR} pack grants. The rules are those of
     * {@link #requireAuctionStaff}: the membership role must match the
     * gateway role and {@code WRITE} needs an explicit
     * {@code can_write = true}. A {@code GESTOR} never skips the assignment.
     *
     * @param courseId identifier of the course cohort
     * @param userId   identifier of the professor or manager
     * @param level    access the operation needs
     * @param roles    authenticated gateway roles of the user
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException
     *         when the user is not staff of the cohort, may not read it or
     *         holds a membership role the gateway roles do not match
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException
     *         when the user may read the cohort but {@code WRITE} is
     *         required and not granted
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no decision
     */
    void requireCourseStaff(String courseId, String userId, CourseAccessLevel level, Set<UserRole> roles);
}
