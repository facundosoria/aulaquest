package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import org.springframework.security.access.AccessDeniedException;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Role gate shared by the auction staff routes (US-8394 T02, DEC-037): ADMIN
 * bypasses the course assignment; PROFESSOR and GESTOR are checked against
 * their Cursos membership, where a GESTOR acts as a professor. The gateway
 * role must match the membership role, which the membership service checks.
 */
final class AuctionStaffGate {

    /** Gateway roles checked against the auction staff membership. */
    private static final Set<UserRole> STAFF_ROLES =
            Collections.unmodifiableSet(EnumSet.of(UserRole.PROFESSOR, UserRole.GESTOR));

    private AuctionStaffGate() {
    }

    /**
     * Requires ADMIN, or a staff role with the given access to the course.
     * A GESTOR never gets the ADMIN bypass.
     * @param memberships Cursos membership authorization
     * @param courseId target cohort
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param level access the operation needs
     * @param deniedMessage message when no accepted role is present
     */
    static void require(CourseMembershipService memberships, String courseId, String userId,
                        Set<UserRole> roles, CourseAccessLevel level, String deniedMessage) {
        if (roles.contains(UserRole.ADMIN)) {
            return;
        }
        if (!UserRole.hasAny(roles, STAFF_ROLES)) {
            throw new AccessDeniedException(deniedMessage);
        }
        memberships.requireAuctionStaff(courseId, userId, level, roles);
    }
}
