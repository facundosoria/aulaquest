package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.CohortOwnershipPort;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * The single access rule of a practical challenge. A challenge with a cohort
 * belongs to it: a teaching role there lets the caller see it, and a professor
 * or coordinator may edit it. The creator has no privilege of its own inside
 * the cohort. A challenge without a cohort keeps the creator rule. The platform
 * administrator may see and edit every challenge of its organization.
 */
@Component
public class ChallengeAccessPolicy {

    /** Authority granted to the platform administrator. */
    private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    /** Teaching roles that may see the challenges of a cohort. */
    private static final Set<TeachingRole> VIEW_ROLES =
            Set.of(TeachingRole.PROFESSOR, TeachingRole.PROFESSOR_READ_ONLY, TeachingRole.GESTOR);

    /** Teaching roles that may edit the challenges of a cohort. */
    private static final Set<TeachingRole> EDIT_ROLES = Set.of(TeachingRole.PROFESSOR, TeachingRole.GESTOR);

    /** Memoized view of the course source, shared by every check of a request. */
    private final RequestTeachingMemberships memberships;

    /** Organization guard: runs before any cohort rule. */
    private OrganizationAccess organizationAccess;

    /** Course source that proves a cohort belongs to the caller's organization. */
    private CohortOwnershipPort cohortOwnership;

    /**
     * Creates the policy.
     * @param teachingMemberships the memoized course source of teaching memberships
     */
    public ChallengeAccessPolicy(RequestTeachingMemberships teachingMemberships) {
        this.memberships = teachingMemberships;
    }

    /**
     * Wires the organization guard, absent in slices without the authorization wiring.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Wires the proof that a cohort belongs to the organization, absent in slices without it.
     * @param ownership course source that confirms a cohort inside an organization
     */
    @Autowired(required = false)
    public void setCohortOwnership(CohortOwnershipPort ownership) {
        this.cohortOwnership = ownership;
    }

    /**
     * Tells whether the caller may see a challenge.
     * @param challenge the challenge
     * @param callerId the id of the caller, may be {@code null}
     * @return {@code true} when the caller may see it
     */
    public boolean canView(PracticalChallengeEntity challenge, String callerId) {
        return administersOrganizationOf(challenge) || hasAccess(challenge, callerId, VIEW_ROLES);
    }

    /**
     * Tells whether the caller may edit a challenge, creating its variants included.
     * @param challenge the challenge
     * @param callerId the id of the caller, may be {@code null}
     * @return {@code true} when the caller may edit it
     */
    public boolean canEdit(PracticalChallengeEntity challenge, String callerId) {
        return administersOrganizationOf(challenge) || hasAccess(challenge, callerId, EDIT_ROLES);
    }

    /**
     * Tells whether the caller may edit a challenge. It is the name the
     * authoring surfaces use, kept next to {@link #canEdit} so a caller does
     * not depend on the wording of the rule.
     * @param challenge the challenge
     * @param callerId the id of the caller, may be {@code null}
     * @return {@code true} when the caller may edit it
     */
    public boolean canEditChallenge(PracticalChallengeEntity challenge, String callerId) {
        return canEdit(challenge, callerId);
    }

    /**
     * Tells whether the caller may see the challenges of a cohort.
     * @param courseCohortId the cohort
     * @param callerId the id of the caller, may be {@code null}
     * @return {@code true} when the caller holds a teaching role that may see them
     */
    public boolean canViewCohort(String courseCohortId, String callerId) {
        return administersCohort(courseCohortId) || hasRoleIn(courseCohortId, callerId, VIEW_ROLES);
    }

    /**
     * Tells whether the caller may edit the challenges of a cohort.
     * @param courseCohortId the cohort
     * @param callerId the id of the caller, may be {@code null}
     * @return {@code true} when the caller holds a teaching role that may edit them
     */
    public boolean canEditCohort(String courseCohortId, String callerId) {
        return administersCohort(courseCohortId) || hasRoleIn(courseCohortId, callerId, EDIT_ROLES);
    }

    /**
     * Requires the caller to see a challenge.
     * @param challenge the challenge
     * @param callerId the id of the caller, may be {@code null}
     * @throws PracticalChallengeNotFoundException when the caller cannot see it
     */
    public void requireView(PracticalChallengeEntity challenge, String callerId) {
        requireOrganization(challenge);
        if (!canView(challenge, callerId)) {
            throw missing(challenge);
        }
    }

    /**
     * Requires the caller to edit a challenge.
     * @param challenge the challenge
     * @param callerId the id of the caller, may be {@code null}
     * @throws PracticalChallengeNotFoundException when the caller cannot see it
     * @throws PracticalChallengeEditForbiddenException when only viewing is allowed
     */
    public void requireEdit(PracticalChallengeEntity challenge, String callerId) {
        requireOrganization(challenge);
        if (canEdit(challenge, callerId)) {
            return;
        }
        if (canView(challenge, callerId)) {
            throw new PracticalChallengeEditForbiddenException(challenge.getId());
        }
        throw missing(challenge);
    }

    private void requireOrganization(PracticalChallengeEntity challenge) {
        if (organizationAccess != null) {
            organizationAccess.requireChallenge(challenge);
        }
    }

    /**
     * Answers for a row that does not exist: the generic not-found when
     * organizations are enforced, so it cannot be told from a foreign row.
     * @param legacyNotFound the coded not-found used when not enforced
     * @return the exception to throw
     */
    public RuntimeException missingResource(RuntimeException legacyNotFound) {
        return organizationAccess == null ? legacyNotFound : organizationAccess.missingResource(legacyNotFound);
    }

    private RuntimeException missing(PracticalChallengeEntity challenge) {
        var notFound = new PracticalChallengeNotFoundException(challenge.getId());
        return organizationAccess == null ? notFound : organizationAccess.missingResource(notFound);
    }

    /**
     * The administrator bypass of the cohort rule, limited to the organization
     * of the challenge: a challenge of another organization is not granted.
     * @param challenge the challenge
     * @return {@code true} when the caller is ADMIN and the challenge is in its organization
     */
    private boolean administersOrganizationOf(PracticalChallengeEntity challenge) {
        if (!isAdministrator()) {
            return false;
        }
        try {
            requireOrganization(challenge);
            return true;
        } catch (ResourceNotFoundException foreign) {
            return false;
        }
    }

    /**
     * The administrator bypass of the cohort rule, limited to the cohorts of the caller's organization:
     * the course source must confirm the cohort inside it. A foreign or missing cohort, or one the
     * source cannot confirm, is never granted: an outage is not a permission.
     * @param courseCohortId the cohort
     * @return {@code true} when the caller is ADMIN and the cohort is in its organization
     */
    private boolean administersCohort(String courseCohortId) {
        if (!isAdministrator()) {
            return false;
        }
        if (organizationAccess == null || !organizationAccess.isMultiOrgMode() || blank(courseCohortId)) {
            return true;
        }
        if (cohortOwnership == null) {
            // Multi-organization without the course source wired: nothing confirms the cohort, so nothing is granted.
            return false;
        }
        try {
            cohortOwnership.requireOwnedBy(courseCohortId, organizationAccess.currentPersonOrganization());
            return true;
        } catch (ResourceNotFoundException | ProviderTransientException foreignOrUnconfirmed) {
            return false;
        }
    }

    private boolean hasAccess(PracticalChallengeEntity challenge, String callerId, Set<TeachingRole> roles) {
        String courseCohortId = challenge.getCourseCohortId();
        if (courseCohortId == null || courseCohortId.isBlank()) {
            return ChallengeOwnership.isCreator(challenge, callerId);
        }
        return hasRoleIn(courseCohortId, callerId, roles);
    }

    /**
     * Reads the platform administration authority from the caller Spring
     * Security already validated. It never reads a request header, so a
     * fabricated role cannot widen the rule.
     * @return {@code true} when the authenticated caller holds the ADMIN role
     */
    private static boolean isAdministrator() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> ADMIN_AUTHORITY.equals(authority.getAuthority()));
    }

    private boolean hasRoleIn(String courseCohortId, String callerId, Set<TeachingRole> roles) {
        if (blank(courseCohortId) || blank(callerId)) {
            return false;
        }
        return memberships.teachingMembershipOf(courseCohortId, callerId)
                .map(TeachingMembership::role)
                .filter(roles::contains)
                .isPresent();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
