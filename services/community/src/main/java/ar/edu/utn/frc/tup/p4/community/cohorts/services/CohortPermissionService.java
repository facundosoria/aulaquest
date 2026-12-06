package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Service evaluating user permissions within cohorts per D8 matrix.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CohortPermissionService {

    /** Permission for organization-wide cohort oversight, separate from route actions. */
    static final String COHORT_OVERSIGHT_PERMISSION = "community.cohort-oversight.read";

    /** Legacy roles retained for the oversight permission during migration. */
    private static final String[] COHORT_OVERSIGHT_LEGACY_ROLES = {"ADMIN", "GESTOR"};

    /** Remote cohort membership inquiry port. */
    private final CohortMembershipPort cohortMembershipPort;

    /** Active student moderator assignment repository. */
    private final CohortModeratorAssignmentJpaRepository moderatorRepository;

    /** Cohort community repository. */
    private final CohortCommunityJpaRepository cohortCommunityJpaRepository;

    /** Organization policy used to scope local and remote cohort access. */
    private final OrganizationPolicy organizationPolicy;

    /** Evaluates organization-wide cohort oversight through authz-starter. */
    private final PermissionEvaluator permissionEvaluator;

    /**
     * Constructs CohortPermissionService with required ports and repositories.
     *
     * @param pMembershipPort cohort membership resolution port
     * @param pModeratorRepo student moderator repository
     * @param pCohortCommunityRepo cohort community repository
     * @param pOrganizationPolicy organization policy used for cohort-scoped access
     * @param pPermissionEvaluator authz-starter permission evaluator
     */
    public CohortPermissionService(final CohortMembershipPort pMembershipPort,
                                   final CohortModeratorAssignmentJpaRepository pModeratorRepo,
                                   final CohortCommunityJpaRepository pCohortCommunityRepo,
                                   final OrganizationPolicy pOrganizationPolicy,
                                   final PermissionEvaluator pPermissionEvaluator) {
        this.cohortMembershipPort = pMembershipPort;
        this.moderatorRepository = pModeratorRepo;
        this.cohortCommunityJpaRepository = pCohortCommunityRepo;
        this.organizationPolicy = pOrganizationPolicy;
        this.permissionEvaluator = pPermissionEvaluator;
    }

    /**
     * Asserts that the cohort belongs to the caller's organization. Callers that skip
     * {@link #resolveRole} because they bypass the membership lookup still need this check.
     *
     * @param cohortId unique identifier of the cohort
     * @param user authenticated user identity from gateway
     */
    public void requireOwnOrganization(final UUID cohortId, final UserIdentity user) {
        organizationPolicy.require(user.organizationId());
        cohortCommunityJpaRepository.findByCohortId(cohortId)
                .ifPresent(row -> organizationPolicy.requirePersonOwns(user, row.getOrganizationId()));
    }

    /**
     * Resolves the effective role for an authenticated user within a given cohort.
     *
     * @param cohortId unique identifier of the cohort
     * @param user authenticated user identity from gateway
     * @return effective community role
     */
    public CommunityRole resolveRole(final UUID cohortId, final UserIdentity user) {
        if (user == null || user.userId() == null) {
            return CommunityRole.NONE;
        }

        requireOwnOrganization(cohortId, user);

        if (hasCohortOversight(user)) {
            // Keep the effective role as domain data for /me and the D8 matrix; access is granted above by authz.
            return staffRole(user);
        }

        final Optional<String> membershipRole = cohortMembershipPort.findRole(cohortId, user.userId());
        if (membershipRole.isEmpty()) {
            return CommunityRole.NONE;
        }

        final String role = membershipRole.get().toUpperCase(Locale.ROOT);
        return switch (role) {
            case "ADMIN" -> CommunityRole.ADMIN;
            case "GESTOR" -> CommunityRole.GESTOR;
            case "PROFESSOR" -> CommunityRole.PROFESSOR;
            case "PROFESSOR_READ_ONLY" -> CommunityRole.PROFESSOR_READ_ONLY;
            case "STUDENT" -> {
                final boolean isModerator = moderatorRepository
                        .existsActiveModeratorAssignment(cohortId, user.userId(), Instant.now());
                yield isModerator ? CommunityRole.STUDENT_MODERATOR : CommunityRole.STUDENT;
            }
            default -> CommunityRole.NONE;
        };
    }

    private boolean hasCohortOversight(final UserIdentity user) {
        final AuthzIdentity identity = new AuthzIdentity(user.userId(), user.organizationId(),
                user.roles() == null ? java.util.Set.of() : user.roles(), false, user.userId() != null,
                null, null, null);
        try {
            permissionEvaluator.require(identity, COHORT_OVERSIGHT_PERMISSION, COHORT_OVERSIGHT_LEGACY_ROLES);
            return true;
        } catch (PermissionDeniedException exception) {
            return false;
        }
    }

    private static CommunityRole staffRole(final UserIdentity user) {
        if (user.roles() != null && user.roles().contains("ADMIN")) {
            return CommunityRole.ADMIN;
        }
        return CommunityRole.GESTOR;
    }

    /**
     * Validates that the community is not in READ_ONLY status, throwing 409 if it is.
     *
     * @param cohortId unique identifier of the cohort
     */
    public void checkCommunityNotReadOnly(final UUID cohortId) {
        final UUID organizationId = organizationPolicy.forCurrentRequest();
        final CohortCommunityEntity community = cohortCommunityJpaRepository.findByCohortId(cohortId)
                .filter(row -> organizationId.equals(row.getOrganizationId()))
                .orElseThrow(() -> CommunityException.notFound("Resource not found"));
        if (community.isReadOnly()) {
            throw CommunityException.communityReadOnly("La comunidad es de solo lectura");
        }
    }

    /**
     * Re-validates, inside a write transaction, that locked content still belongs to the cohort the
     * caller was authorized against before the transaction opened.
     *
     * @param authorizedCohortId cohort the role was resolved for
     * @param currentCohortId cohort of the locked content
     */
    public static void requireSameCohort(final UUID authorizedCohortId, final UUID currentCohortId) {
        if (!authorizedCohortId.equals(currentCohortId)) {
            throw CommunityException.conflict("El contenido cambio de cohorte mientras se procesaba la solicitud");
        }
    }

    /**
     * Revokes active moderator assignments for a student in a cohort.
     *
     * @param cohortId unique identifier of the cohort
     * @param studentUserId unique identifier of the student
     * @param revokedAt instant when revocation took effect
     * @param reason reason for revocation
     * @return number of assignments revoked
     */
    @org.springframework.transaction.annotation.Transactional
    public int revokeActiveModerators(final UUID cohortId,
                                      final UUID studentUserId,
                                      final Instant revokedAt,
                                      final String reason) {
        final Instant effectiveRevokedAt = revokedAt != null ? revokedAt : Instant.now();
        return moderatorRepository.revokeActiveAssignments(cohortId, studentUserId, effectiveRevokedAt, reason);
    }

    /**
     * Revokes assignments for one cohort owner organization after an unenrollment event.
     * @param cohortId unique identifier of the cohort
     * @param studentUserId unique identifier of the student
     * @param organizationId event organization
     * @param revokedAt instant when revocation took effect
     * @param reason reason for revocation
     * @return number of assignments revoked
     */
    @org.springframework.transaction.annotation.Transactional
    public int revokeActiveModerators(final UUID cohortId, final UUID studentUserId,
            final UUID organizationId, final Instant revokedAt, final String reason) {
        final Instant effectiveRevokedAt = revokedAt != null ? revokedAt : Instant.now();
        return moderatorRepository.revokeActiveAssignmentsInOrganization(cohortId, studentUserId,
                organizationPolicy.require(organizationId), effectiveRevokedAt, reason);
    }
}
