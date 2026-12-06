package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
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
 * Access gate of the student chest routes (US-12003 T03): a user id, an
 * enabled market, then ADMIN and MS skip the enrollment (US-5214 T05) and
 * anyone else must be a student of the course.
 *
 * <p>It differs from the store on purpose: the listing and the detail share
 * one rule, a GESTOR is checked as a student (DEC-021), and the detail runs
 * it before looking the chest up, so a caller without access gets 403 for any
 * chest id.</p>
 *
 * <p>The controller calls it before the service opens its transaction, so the
 * remote Cursos calls never hold a database connection. The client memoizes
 * the membership of a cohort and user for the whole request.</p>
 */
@Component
@RequiredArgsConstructor
public class ChestStudentAccessGate {

    /** Logger of the denials. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChestStudentAccessGate.class);

    /** Roles that read the chests of a course without the enrollment check. */
    private static final Set<UserRole> ENROLLMENT_BYPASS_ROLES =
            Collections.unmodifiableSet(EnumSet.of(UserRole.ADMIN, UserRole.MS));

    /** Course market availability. */
    private final CourseMarketAvailabilityService market;

    /** Cursos membership authorization. */
    private final CourseMembershipService memberships;

    /**
     * Requires a user id, the course market enabled and, unless the caller is
     * ADMIN or MS, a student of the course.
     *
     * @param courseId course of the request
     * @param userId validated gateway identity
     * @param roles authenticated roles; {@code null} counts as none
     */
    public void require(String courseId, String userId, Set<UserRole> roles) {
        if (userId == null || userId.isBlank()) {
            LOGGER.warn("Access denied: no user id for the student chests of course {}", courseId);
            throw new StudentNotEnrolledException(userId, courseId);
        }
        market.requireEnabled(courseId, userId);
        if (roles != null && UserRole.hasAny(roles, ENROLLMENT_BYPASS_ROLES)) {
            return;
        }
        memberships.requireStudent(courseId, userId);
    }
}
