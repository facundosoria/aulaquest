package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Implementation of {@link CourseMembershipService} (US-7369 T01).
 *
 * <p>The rules read the role and flags of {@link CohortMembership}
 * directly, not {@code CourseMembership}: that mapping lets a
 * {@code GESTOR} in and reads an absent {@code can_write} as granted,
 * and neither is allowed here. Only the staff gate admits a
 * {@code GESTOR}, as a professor with explicit flags, and only when the
 * gateway role matches the membership role (DEC-037): auctions, catalog
 * management and goals, as the {@code GESTOR} pack grants.</p>
 */
@Service
@RequiredArgsConstructor
public class CourseMembershipServiceImpl implements CourseMembershipService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseMembershipServiceImpl.class);

    /**
     * Message for a user who does not teach the course.
     */
    private static final String NOT_ASSIGNED_MESSAGE = "El docente no está asignado al curso ";

    /**
     * Message for a professor who may read the course but not change it.
     */
    private static final String READ_ONLY_MESSAGE = "El docente tiene acceso de solo lectura al curso ";

    /**
     * Roles that read a course as a professor; {@code GESTOR} is only
     * admitted by the staff gate.
     */
    private static final Set<MembershipRole> PROFESSOR_READ_ROLES =
            Collections.unmodifiableSet(EnumSet.of(MembershipRole.PROFESSOR, MembershipRole.PROFESSOR_READ_ONLY));

    /**
     * Roles that change a course as a professor.
     */
    private static final Set<MembershipRole> PROFESSOR_WRITE_ROLES =
            Collections.unmodifiableSet(EnumSet.of(MembershipRole.PROFESSOR));

    /**
     * Client to query the membership of a user in Cursos.
     */
    private final CourseCohortClient courseCohortClient;

    /**
     * {@inheritDoc}
     */
    @Override
    public void requireStudent(String courseId, String userId) {
        if (isBlank(courseId) || isBlank(userId)) {
            LOGGER.warn("Access denied: no user or course id for a student of course {}", courseId);
            throw new StudentNotEnrolledException(userId, courseId);
        }
        CohortMembership membership = courseCohortClient.findMembership(courseId, userId);
        if (membership.role() != MembershipRole.STUDENT || !membership.canRead()) {
            LOGGER.warn("Access denied: Student {} is not enrolled in course {} (role={}, canRead={})",
                    userId, courseId, membership.role(), membership.canRead());
            throw new StudentNotEnrolledException(userId, courseId);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requireProfessor(String courseId, String userId, CourseAccessLevel level) {
        requireStaff(courseId, userId, level, PROFESSOR_READ_ROLES, PROFESSOR_WRITE_ROLES);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requireAuctionStaff(String courseId, String userId, CourseAccessLevel level, Set<UserRole> roles) {
        requireCourseStaff(courseId, userId, level, roles);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requireCourseStaff(String courseId, String userId, CourseAccessLevel level, Set<UserRole> roles) {
        Set<MembershipRole> readRoles = EnumSet.noneOf(MembershipRole.class);
        Set<MembershipRole> writeRoles = EnumSet.noneOf(MembershipRole.class);
        if (roles.contains(UserRole.PROFESSOR)) {
            readRoles.addAll(PROFESSOR_READ_ROLES);
            writeRoles.addAll(PROFESSOR_WRITE_ROLES);
        }
        if (roles.contains(UserRole.GESTOR)) {
            readRoles.add(MembershipRole.GESTOR);
            writeRoles.add(MembershipRole.GESTOR);
        }
        requireStaff(courseId, userId, level, readRoles, writeRoles);
    }

    /**
     * Requires a staff membership with the given access.
     *
     * @param courseId   identifier of the course cohort
     * @param userId     identifier of the user
     * @param level      access the operation needs
     * @param readRoles  roles that read the course with {@code can_read}
     * @param writeRoles roles that change the course with an explicit
     *                   {@code can_write = true}
     */
    private void requireStaff(String courseId, String userId, CourseAccessLevel level,
                              Set<MembershipRole> readRoles, Set<MembershipRole> writeRoles) {
        if (isBlank(courseId) || isBlank(userId)) {
            LOGGER.warn("Access denied: no user or course id for a professor of course {}", courseId);
            throw new ProfessorNotAssignedToCourseException(NOT_ASSIGNED_MESSAGE + courseId,
                    MarketException.params("courseId", courseId));
        }
        CohortMembership membership = courseCohortClient.findMembership(courseId, userId);
        if (!readRoles.contains(membership.role()) || !membership.canRead()) {
            LOGGER.warn("Access denied: Professor {} does not teach course {} (role={}, canRead={})",
                    userId, courseId, membership.role(), membership.canRead());
            throw new ProfessorNotAssignedToCourseException(NOT_ASSIGNED_MESSAGE + courseId,
                    MarketException.params("courseId", courseId));
        }
        if (level == CourseAccessLevel.WRITE
                && (!writeRoles.contains(membership.role()) || !Boolean.TRUE.equals(membership.canWrite()))) {
            LOGGER.warn("Access denied: Professor {} has read-only access to course {} (role={}, canWrite={})",
                    userId, courseId, membership.role(), membership.canWrite());
            throw new ProfessorReadOnlyException(READ_ONLY_MESSAGE + courseId,
                    MarketException.params("courseId", courseId));
        }
    }

    /**
     * Tells whether an identifier is missing or blank.
     *
     * @param value identifier to check
     * @return {@code true} when {@code null} or blank
     */
    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
