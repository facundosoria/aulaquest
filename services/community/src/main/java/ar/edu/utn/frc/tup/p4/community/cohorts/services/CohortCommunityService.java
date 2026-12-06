package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseRecorder;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.CohortCommunityResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.CohortMeResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.CohortPermissionsResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermissions;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Entry points of the cohort community (HU-C1.1): serves the community
 * itself and the caller view ({@code /me}) with the effective D8 role.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CohortCommunityService {

    /** Logger of the service. */
    private static final Logger LOG = LoggerFactory.getLogger(CohortCommunityService.class);

    /** User-visible name used when tpi-course does not send the course name. */
    private static final String FALLBACK_COMMUNITY_NAME = "Comunidad de la cohorte";

    /** Wire role of every student, moderator or not (see CA1). */
    private static final String WIRE_ROLE_STUDENT = "STUDENT";

    /** Default community status if not provided by course. */
    private static final String STATUS_ACTIVE = "ACTIVE";

    /** Read-only community status for archived cohorts. */
    private static final String STATUS_READ_ONLY = "READ_ONLY";

    /** Archived community status from course. */
    private static final String STATUS_ARCHIVED = "ARCHIVED";

    /** Read-only community status from course. */
    private static final String STATUS_READ_ONLY_RAW = "READ_ONLY";

    /** Message for callers without access to the cohort community. */
    private static final String NO_ACCESS_DETAIL = "No tenés acceso a esta comunidad";

    /** Cohort community persistence. */
    private final CohortCommunityJpaRepository communityRepository;

    /** Guard for cohort authorization and membership. */
    private final CohortAccessGuard accessGuard;

    /** tpi-course client providing cohort data for on-demand provisioning. */
    private final CourseClient courseClient;

    /** Transaction template for isolated insert attempts. */
    private final TransactionTemplate transactionTemplate;

    /** Records global resolution releases and notices on archive. */
    private final ChallengeReleaseRecorder releases;

    /** Resolves organization ownership. */
    private final OrganizationPolicy organizationPolicy;

    /**
     * Constructs the service with its collaborators.
     *
     * @param pCommunityRepository cohort community repository
     * @param pAccessGuard authorization guard
     * @param pCourseClient tpi-course client
     * @param pTransactionTemplate transaction template
     * @param pReleases global release writer
     * @param pOrganizationPolicy organization policy used for cohort ownership
     */
    @Autowired
    public CohortCommunityService(final CohortCommunityJpaRepository pCommunityRepository,
                                  final CohortAccessGuard pAccessGuard,
                                  final CourseClient pCourseClient,
                                  final TransactionTemplate pTransactionTemplate,
                                  final OrganizationPolicy pOrganizationPolicy,
                                  final ChallengeReleaseRecorder pReleases) {
        this.releases = pReleases;
        this.communityRepository = pCommunityRepository;
        this.accessGuard = pAccessGuard;
        this.courseClient = pCourseClient;
        this.transactionTemplate = pTransactionTemplate;
        this.organizationPolicy = pOrganizationPolicy;
    }

    /**
     * Creates a service with the default organization policy for direct callers.
     * @param pCommunityRepository cohort community repository
     * @param pAccessGuard authorization guard
     * @param pCourseClient tpi-course client
     * @param pTransactionTemplate transaction template
     * @param pReleases global release writer
     */
    public CohortCommunityService(final CohortCommunityJpaRepository pCommunityRepository,
            final CohortAccessGuard pAccessGuard, final CourseClient pCourseClient,
            final TransactionTemplate pTransactionTemplate, final ChallengeReleaseRecorder pReleases) {
        this(pCommunityRepository, pAccessGuard, pCourseClient, pTransactionTemplate,
                new OrganizationPolicy(), pReleases);
    }

    /**
     * Returns the cohort community, provisioning it on first visit when the
     * cohort is known to tpi-course. Rejects non-members with 403. Carries the
     * color the teacher chose for the cohort, read from tpi-course through a
     * short cache: it is only decoration, so it is {@code null} instead of an
     * error when tpi-course cannot tell.
     *
     * @param cohortId cohort to look up
     * @param caller gateway identity of the caller
     * @return the provisioned community
     */
    public CohortCommunityResponse getCommunity(final UUID cohortId, final GatewayPrincipal caller) {
        accessGuard.requireMember(cohortId, caller, NO_ACCESS_DETAIL);
        final CohortCommunityEntity community = findOrCreate(cohortId, organizationPolicy.forPerson(caller));
        return toCommunityResponse(community,
                courseClient.getCohortColor(cohortId, community.getOrganizationId()).orElse(null));
    }

    /**
     * Returns the caller view of the cohort community. Non-members get 403.
     *
     * @param cohortId cohort to look up
     * @param caller gateway identity of the caller
     * @return the effective role view
     */
    public CohortMeResponse getMe(final UUID cohortId, final GatewayPrincipal caller) {
        final CommunityRole role = accessGuard.requireMember(cohortId, caller, NO_ACCESS_DETAIL);
        final CohortCommunityEntity community = findOrCreate(cohortId, organizationPolicy.forPerson(caller));
        return new CohortMeResponse(
                caller.userId(),
                cohortId,
                wireRole(role),
                role == CommunityRole.STUDENT_MODERATOR,
                community.isReadOnly(),
                CohortPermissionsResponse.from(CohortPermissions.forRole(role)));
    }

    /**
     * Provisions the community of a cohort from tpi-course data when it does not exist yet.
     *
     * @param cohortId cohort to provision
     * @return the existing or newly created community
     */
    public CohortCommunityEntity ensureProvisioned(final UUID cohortId) {
        return ensureProvisioned(cohortId, organizationPolicy.forCurrentRequest());
    }

    /**
     * Provisions a cohort using organization context from a trusted event.
     * @param cohortId cohort to provision
     * @param organizationId organization in the event envelope
     * @return the existing or newly created community
     */
    public CohortCommunityEntity ensureProvisioned(final UUID cohortId, final UUID organizationId) {
        return findOrCreate(cohortId, organizationPolicy.require(organizationId));
    }

    /**
     * Validates an event's organization with a Courses lookup scoped to it.
     * A cohort of another organization is answered as not found by Courses.
     * @param cohortId cohort identifier from an event
     * @param organizationId organization from the event envelope
     */
    public void validateEventOrganization(final UUID cohortId, final UUID organizationId) {
        final UUID resolvedOrganizationId = organizationPolicy.require(organizationId);
        communityRepository.findByCohortId(cohortId)
                .ifPresent(existing -> organizationPolicy.requireMatches(organizationId, existing.getOrganizationId()));
        final CourseClient.CourseCohort cohort = courseClient.getCohort(cohortId, resolvedOrganizationId);
        requireCohortOwner(organizationId, cohort);
    }

    /**
     * Archives the community of a cohort, setting its status to READ_ONLY
     * and persisting the archival instant. Provisions the community if missing.
     *
     * @param cohortId cohort to archive
     * @param archivedAt instant when the cohort was archived
     * @return the archived community
     */
    public CohortCommunityEntity archive(final UUID cohortId, final Instant archivedAt) {
        return archive(cohortId, archivedAt, organizationPolicy.forCurrentRequest());
    }

    /**
     * Archives a cohort using organization context from a trusted event.
     * @param cohortId cohort to archive
     * @param archivedAt event timestamp
     * @param organizationId organization in the event envelope
     * @return the archived community
     */
    public CohortCommunityEntity archive(final UUID cohortId, final Instant archivedAt,
            final UUID organizationId) {
        final CohortCommunityEntity community = findOrCreate(cohortId, organizationPolicy.require(organizationId));
        final Instant effectiveArchivedAt = archivedAt != null ? archivedAt : Instant.now();
        return transactionTemplate.execute(status -> {
            final boolean wasReadOnly = STATUS_READ_ONLY.equals(community.getStatus());
            final boolean wasArchivedByAdmin = community.isArchivedByAdmin();
            if (!wasReadOnly || community.getArchivedAt() == null || wasArchivedByAdmin) {
                community.setStatus(STATUS_READ_ONLY);
                if (!wasReadOnly || community.getArchivedAt() == null) {
                    community.setArchivedAt(effectiveArchivedAt);
                }
                community.setArchivedByAdmin(false);
                communityRepository.saveAndFlush(community);
            }
            // Only the real end of the cohort announces: a transition to READ_ONLY, or the course archive of a
            // community an administrator had archived (that archive is reversible and records no release, D18).
            // A community that was already READ_ONLY otherwise (archived before the notices existed, or
            // provisioned as READ_ONLY without archived_at) must not announce its historical releases.
            if (!wasReadOnly || wasArchivedByAdmin) {
                releases.archive(cohortId, effectiveArchivedAt);
            }
            return community;
        });
    }

    private CohortCommunityEntity findOrCreate(final UUID cohortId, final UUID organizationId) {
        final CohortCommunityEntity existing = communityRepository.findByCohortId(cohortId).orElse(null);
        if (existing != null) {
            if (!organizationId.equals(existing.getOrganizationId())) {
                throw CommunityException.notFound("Resource not found");
            }
            return existing;
        }
        return createFromCourse(cohortId, organizationId);
    }

    /**
     * Confirms that the cohort belongs to the requested organization. The lookup is already scoped
     * by that organization: Courses receives {@code organization_id} and answers not found for a
     * cohort of another organization (or an unknown one), which {@code CourseClient} maps to a
     * not-found error before this check runs. A successful scoped response therefore proves
     * ownership, the same rule tpi-llm applies to its course ownership check. Courses does not
     * report the owner in its cohort response; if it ever does, the reported owner is compared
     * and a different one is treated as not found.
     * @param organizationId organization the lookup was scoped to
     * @param cohort cohort returned by Courses
     */
    private void requireCohortOwner(final UUID organizationId, final CourseClient.CourseCohort cohort) {
        if (cohort.organizationId() != null) {
            organizationPolicy.requireMatches(organizationId, cohort.organizationId());
        } else {
            organizationPolicy.require(organizationId);
        }
    }

    private CohortCommunityEntity createFromCourse(final UUID cohortId, final UUID organizationId) {
        final CourseClient.CourseCohort cohort = courseClient.getCohort(cohortId, organizationId);
        requireCohortOwner(organizationId, cohort);
        final String communityName = communityName(cohortId, cohort);
        try {
            return transactionTemplate.execute(status -> {
                final CohortCommunityEntity community = new CohortCommunityEntity();
                community.setId(UUID.randomUUID());
                community.setCohortId(cohortId);
                community.setOrganizationId(organizationId);
                community.setCourseBaseId(cohort.courseBaseId());
                community.setName(communityName);

                final String rawStatus = cohort.status();
                final String normalizedStatus = rawStatus != null ? rawStatus.toUpperCase(Locale.ROOT) : STATUS_ACTIVE;

                if (STATUS_ARCHIVED.equals(normalizedStatus)) {
                    community.setStatus(STATUS_READ_ONLY);
                    community.setArchivedAt(Instant.now());
                } else if (STATUS_READ_ONLY_RAW.equals(normalizedStatus)) {
                    community.setStatus(STATUS_READ_ONLY);
                } else {
                    community.setStatus(STATUS_ACTIVE);
                }

                final CohortCommunityEntity saved = communityRepository.saveAndFlush(community);
                if (saved.isReadOnly()) {
                    releases.archive(cohortId, Instant.now());
                }
                return saved;
            });
        } catch (DataIntegrityViolationException raceLost) {
            final CohortCommunityEntity community = communityRepository.findByCohortId(cohortId)
                    .orElseThrow(() -> raceLost);
            if (!organizationId.equals(community.getOrganizationId())) {
                final CommunityException hidden = CommunityException.notFound("Resource not found");
                hidden.initCause(raceLost);
                throw hidden;
            }
            return community;
        }
    }

    // The name the cohort shows its students, then the course name. Both are optional in tpi-course and
    // cohort_communities.name is NOT NULL.
    private static String communityName(final UUID cohortId, final CourseClient.CourseCohort cohort) {
        if (hasText(cohort.displayName())) {
            return cohort.displayName();
        }
        if (hasText(cohort.courseBaseName())) {
            return cohort.courseBaseName();
        }
        LOG.warn("tpi-course sent no cohort or course name for cohort {}; using the fallback community name",
                cohortId);
        return FALLBACK_COMMUNITY_NAME;
    }

    private static boolean hasText(final String value) {
        return value != null && !value.isBlank();
    }

    private static String wireRole(final CommunityRole role) {
        return role == CommunityRole.STUDENT_MODERATOR ? WIRE_ROLE_STUDENT : role.name();
    }

    private static CohortCommunityResponse toCommunityResponse(final CohortCommunityEntity community,
                                                               final String cohortColor) {
        return new CohortCommunityResponse(
                community.getId(),
                community.getCohortId(),
                community.getCourseBaseId(),
                community.getName(),
                community.getStatus(),
                community.getCreatedAt(),
                community.getArchivedAt(),
                cohortColor);
    }
}
