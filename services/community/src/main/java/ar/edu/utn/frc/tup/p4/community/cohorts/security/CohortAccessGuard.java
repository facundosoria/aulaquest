package ar.edu.utn.frc.tup.p4.community.cohorts.security;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Entry point of cohort authorization: resolves the caller's effective role
 * (D8) and rejects the request with 403 {@code access-denied} when the role
 * does not grant the required {@link CohortPermission} or membership.
 */
@Component
public final class CohortAccessGuard {

    /** Service resolving the effective cohort role of a user. */
    private final CohortPermissionService permissionService;

    /**
     * Constructs the guard with the role resolver.
     *
     * @param pPermissionService cohort role resolution service
     */
    public CohortAccessGuard(final CohortPermissionService pPermissionService) {
        this.permissionService = pPermissionService;
    }

    /**
     * Asserts that the caller holds the given permission within the cohort.
     *
     * @param cohortId cohort to authorize against
     * @param caller identity propagated by the gateway
     * @param permission required action
     * @return the effective cohort role that granted the permission
     */
    public CommunityRole require(final UUID cohortId, final GatewayPrincipal caller, final CohortPermission permission) {
        requirePerson(caller);
        final UserIdentity user = UserIdentity.from(caller);
        final CommunityRole role = permissionService.resolveRole(cohortId, user);
        requireRole(role, permission);
        return role;
    }

    /**
     * Same checks as {@link #require} for a role the caller already
     * resolved, so that no remote call is made.
     *
     * @param caller identity propagated by the gateway
     * @param role effective cohort role of the caller
     * @param permission required action
     */
    public void requireResolved(final GatewayPrincipal caller, final CommunityRole role,
                                final CohortPermission permission) {
        requirePerson(caller);
        requireRole(role, permission);
    }

    /**
     * Asserts that a resolved role grants the permission, with no remote call.
     *
     * @param role effective cohort role of the caller
     * @param permission required action
     */
    public void requireRole(final CommunityRole role, final CohortPermission permission) {
        if (!CohortPermissions.forRole(role).allows(permission)) {
            throw CommunityException.accessDenied("Your cohort role does not allow this action");
        }
    }

    /**
     * Asserts that the caller has membership/access to the cohort.
     *
     * @param cohortId cohort to authorize against
     * @param caller identity propagated by the gateway
     * @param errorMessage message when access is denied
     * @return the resolved effective role
     */
    public CommunityRole requireMember(final UUID cohortId, final GatewayPrincipal caller, final String errorMessage) {
        if (caller == null || !caller.isPerson() || caller.userId() == null) {
            throw CommunityException.accessDenied("A user identity is required");
        }
        final UserIdentity user = UserIdentity.from(caller);
        final CommunityRole role = permissionService.resolveRole(cohortId, user);
        if (!role.hasAccess()) {
            throw CommunityException.accessDenied(errorMessage);
        }
        return role;
    }

    private static void requirePerson(final GatewayPrincipal caller) {
        if (caller == null || !caller.isPerson() || caller.userId() == null) {
            throw CommunityException.accessDenied("A user identity is required");
        }
    }
}
