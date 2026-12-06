package com.utn.socialnotifications.notifications.externalgroup;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides who may read or configure the groups of a course, from the projected memberships.
 * An administrator passes both checks.
 */
@Component
public class CourseGroupAccess {

    /** Authority granted to administrators. */
    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    /** Projected course memberships. */
    private final CourseMembershipProjectionRepository memberships;

    /**
     * Creates the guard.
     *
     * @param membershipRepository projected course memberships.
     */
    public CourseGroupAccess(final CourseMembershipProjectionRepository membershipRepository) {
        this.memberships = membershipRepository;
    }

    /**
     * Rejects a caller who is not an active member of the course.
     *
     * @param courseId course identifier.
     * @param userId caller.
     * @param authentication caller authorities.
     */
    @Transactional(readOnly = true)
    public void requireMember(final UUID courseId, final UUID userId, final Authentication authentication) {
        if (isAdmin(authentication) || activeMembership(courseId, userId).isPresent()) {
            return;
        }
        throw ApiException.notACourseMember();
    }

    /**
     * Rejects a caller who is not an active professor of the course.
     *
     * @param courseId course identifier.
     * @param userId caller.
     * @param authentication caller authorities.
     */
    @Transactional(readOnly = true)
    public void requireProfessor(final UUID courseId, final UUID userId, final Authentication authentication) {
        if (isAdmin(authentication)) {
            return;
        }
        boolean professor = activeMembership(courseId, userId)
                .map(membership -> membership.getRole() == ParticipantRole.PROFESSOR)
                .orElse(false);
        if (!professor) {
            throw ApiException.notTheCourseProfessor();
        }
    }

    private Optional<CourseMembershipProjection> activeMembership(final UUID courseId, final UUID userId) {
        return memberships.findByCourseIdAndUserId(courseId, userId).filter(CourseMembershipProjection::isActive);
    }

    private static boolean isAdmin(final Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ROLE_ADMIN::equals);
    }
}
