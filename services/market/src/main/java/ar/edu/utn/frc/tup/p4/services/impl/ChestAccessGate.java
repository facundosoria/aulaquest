package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Access gate of the chest management routes (US-12002 T06), with the checks
 * and order of goals and offers: a user id, an enabled market, then ADMIN
 * skips the course assignment (US-5214 T05) and PROFESSOR or GESTOR must be
 * a professor of the course with the requested access. A GESTOR membership is
 * denied until vault Q-024 decides otherwise.
 *
 * <p>The controller calls it before the service opens its transaction, so the
 * remote Cursos calls never hold a database connection. The second Cursos
 * lookup ({@code requireProfessor}) is not a second HTTP call: the client
 * memoizes the membership of a cohort and user for the whole request.</p>
 */
@Component
@RequiredArgsConstructor
public class ChestAccessGate {

    /** Logger of the denials. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChestAccessGate.class);

    /** Gateway roles checked against the course membership. */
    private static final Set<UserRole> INSTRUCTOR_ROLES =
            Collections.unmodifiableSet(EnumSet.of(UserRole.PROFESSOR, UserRole.GESTOR));

    /** Prefix of the denial message; the course id is appended. */
    private static final String NOT_ASSIGNED_MESSAGE = "Usuario no posee permisos de docente asignado al curso: ";

    /** Course market availability. */
    private final CourseMarketAvailabilityService market;

    /** Cursos membership authorization. */
    private final CourseMembershipService memberships;

    /**
     * Requires a user id, the course market enabled and, unless the caller is
     * ADMIN, a professor of the course with the given access.
     *
     * @param courseId course of the request
     * @param userId validated gateway identity
     * @param roles authenticated roles; {@code null} counts as none
     * @param level access the operation needs
     */
    public void require(String courseId, String userId, Set<UserRole> roles, CourseAccessLevel level) {
        if (userId == null || userId.isBlank()) {
            LOGGER.warn("Access denied: no user id for the chests of course {}", courseId);
            throw notAssigned(courseId);
        }
        market.requireEnabled(courseId, userId);
        Set<UserRole> granted = roles == null ? Set.of() : roles;
        if (granted.contains(UserRole.ADMIN)) {
            return;
        }
        if (!UserRole.hasAny(granted, INSTRUCTOR_ROLES)) {
            LOGGER.warn("Access denied: user {} with roles {} manages no chests of course {}", userId, granted,
                    courseId);
            throw notAssigned(courseId);
        }
        memberships.requireProfessor(courseId, userId, level);
    }

    /**
     * Builds the 403 of a caller who is not a professor of the course.
     *
     * @param courseId course of the request
     * @return the exception to throw
     */
    private static ProfessorNotAssignedToCourseException notAssigned(String courseId) {
        return new ProfessorNotAssignedToCourseException(NOT_ASSIGNED_MESSAGE + courseId,
                MarketException.params("courseId", courseId));
    }
}
