package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityDetailResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityListRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityPageResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunitySummaryResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminReprovisionRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminUpdateCommunityStatusRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.AdminCommunityStatsRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortActivity;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service providing administrative management and oversight of cohort communities.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AdminCommunityService {

    /** Fallback name if tpi-course returns no cohort name or course base name. */
    private static final String FALLBACK_NAME = "Comunidad de la cohorte";

    /** Active participants window: 7 days. */
    private static final Duration ACTIVE_WINDOW = Duration.ofDays(7);

    /** Scale for rounding percentages. */
    private static final double PCT_SCALE = 1000.0;

    /** Scale division for rounding percentages. */
    private static final double PCT_DECIMALS = 10.0;

    /** Status string for active communities. */
    private static final String STATUS_ACTIVE = "ACTIVE";

    /** Status string for read-only communities. */
    private static final String STATUS_READ_ONLY = "READ_ONLY";

    /** Entity field and audit detail key for status. */
    private static final String FIELD_STATUS = "status";

    /** Entity field and audit detail key for name. */
    private static final String FIELD_NAME = "name";

    /** Cohort community repository. */
    private final CohortCommunityJpaRepository communityRepository;

    /** Cohort community service for provisioning. */
    private final CohortCommunityService cohortCommunityService;

    /** Batch stats repository for admin lists. */
    private final AdminCommunityStatsRepository adminStatsRepository;

    /** Single cohort stats repository. */
    private final CohortStatsRepository cohortStatsRepository;

    /** Course service client. */
    private final CourseClient courseClient;

    /** Moderation audit service. */
    private final ModerationAuditService moderationAuditService;

    /** Organization policy guard. */
    private final OrganizationPolicy organizationPolicy;

    /** System clock. */
    private Clock clock = Clock.systemUTC();

    /**
     * Constructs the admin community service with the 7 required collaborators.
     *
     * @param pCommunityRepository community JPA repository
     * @param pCohortCommunityService cohort community service
     * @param pAdminStatsRepository admin stats batch repository
     * @param pCohortStatsRepository cohort single stats repository
     * @param pCourseClient course client
     * @param pModerationAuditService moderation audit service
     * @param pOrganizationPolicy organization policy
     */
    public AdminCommunityService(final CohortCommunityJpaRepository pCommunityRepository,
                                 final CohortCommunityService pCohortCommunityService,
                                 final AdminCommunityStatsRepository pAdminStatsRepository,
                                 final CohortStatsRepository pCohortStatsRepository,
                                 final CourseClient pCourseClient,
                                 final ModerationAuditService pModerationAuditService,
                                 final OrganizationPolicy pOrganizationPolicy) {
        this.communityRepository = pCommunityRepository;
        this.cohortCommunityService = pCohortCommunityService;
        this.adminStatsRepository = pAdminStatsRepository;
        this.cohortStatsRepository = pCohortStatsRepository;
        this.courseClient = pCourseClient;
        this.moderationAuditService = pModerationAuditService;
        this.organizationPolicy = pOrganizationPolicy;
    }

    /**
     * Sets the clock used for activity windows and timestamps (testing hook).
     *
     * @param pClock system clock
     */
    void setClock(final Clock pClock) {
        this.clock = pClock;
    }

    /**
     * Lists cohort communities for the administrator's organization with pagination and counters.
     *
     * @param request query parameters and filters
     * @param caller gateway principal of the administrator
     * @return page of community summaries
     */
    @Transactional(readOnly = true)
    public AdminCommunityPageResponse list(final AdminCommunityListRequest request,
                                           final GatewayPrincipal caller) {
        final UUID callerOrg = organizationPolicy.forPerson(caller);
        if (request.organizationId() != null) {
            organizationPolicy.requireMatches(callerOrg, request.organizationId());
        }

        final Specification<CohortCommunityEntity> spec = buildSpecification(callerOrg, request);
        final Sort sort = buildSort(request);
        final PageRequest pageRequest = PageRequest.of(request.page(), request.size(), sort);

        final Page<CohortCommunityEntity> page = communityRepository.findAll(spec, pageRequest);
        final List<UUID> cohortIds = page.getContent().stream()
                .map(CohortCommunityEntity::getCohortId)
                .toList();

        final Instant since = clock.instant().minus(ACTIVE_WINDOW);
        final Map<UUID, AdminCommunityStatsRepository.CommunityCounters> countersMap =
                adminStatsRepository.findCounters(cohortIds, since);

        final List<AdminCommunitySummaryResponse> items = page.getContent().stream()
                .map(community -> {
                    final AdminCommunityStatsRepository.CommunityCounters counters =
                            countersMap.getOrDefault(community.getCohortId(),
                                    AdminCommunityStatsRepository.CommunityCounters.empty());
                    return new AdminCommunitySummaryResponse(
                            community.getId(),
                            community.getCohortId(),
                            community.getOrganizationId(),
                            community.getCourseBaseId(),
                            community.getName(),
                            community.getStatus(),
                            community.getCreatedAt(),
                            community.getArchivedAt(),
                            counters.postsCount(),
                            counters.questionsCount(),
                            counters.questionsUnansweredCount(),
                            counters.openReportsCount(),
                            counters.activeParticipants7d()
                    );
                })
                .toList();

        return new AdminCommunityPageResponse(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /**
     * Retrieves full administrative details and activity metrics of a cohort community.
     *
     * @param cohortId unique identifier of the cohort
     * @param caller gateway principal of the administrator
     * @return detailed community view
     */
    @Transactional
    public AdminCommunityDetailResponse get(final UUID cohortId, final GatewayPrincipal caller) {
        final UUID callerOrg = organizationPolicy.forPerson(caller);
        final CohortCommunityEntity community = cohortCommunityService.ensureProvisioned(cohortId, callerOrg);
        return toDetailResponse(community);
    }

    /**
     * Updates the community status (archive to READ_ONLY or reactivate to ACTIVE).
     *
     * @param cohortId unique identifier of the cohort
     * @param request target status and mandatory justification
     * @param caller gateway principal of the administrator
     * @return updated community detail
     */
    @Transactional
    public AdminCommunityDetailResponse updateStatus(final UUID cohortId,
                                                     final AdminUpdateCommunityStatusRequest request,
                                                     final GatewayPrincipal caller) {
        final CohortCommunityEntity community = communityRepository.findByCohortId(cohortId)
                .orElseThrow(() -> CommunityException.notFound("Resource not found"));

        organizationPolicy.requirePersonOwns(UserIdentity.from(caller), community.getOrganizationId());

        final String targetStatus = request.status().toUpperCase(Locale.ROOT);
        final String previousStatus = community.getStatus();
        if (targetStatus.equalsIgnoreCase(previousStatus)) {
            throw CommunityException.conflict("La comunidad ya se encuentra en estado " + targetStatus);
        }

        final Instant now = clock.instant();
        final String action;
        if (STATUS_READ_ONLY.equals(targetStatus)) {
            community.setStatus(STATUS_READ_ONLY);
            community.setArchivedAt(now);
            community.setArchivedByAdmin(true);
            action = ModerationAuditLogEntity.ACTION_ARCHIVE_COMMUNITY;
        } else {
            community.setStatus(STATUS_ACTIVE);
            community.setArchivedAt(null);
            community.setArchivedByAdmin(false);
            action = ModerationAuditLogEntity.ACTION_REACTIVATE_COMMUNITY;
        }

        // D18: the admin archive is reversible, so it grants READ_ONLY visibility but records no release and
        // no notice. Only the course-driven archive (COURSE_COHORT_ARCHIVED) releases resolutions for good;
        // archived_by_admin lets it do so even when it finds the community already READ_ONLY.
        final CohortCommunityEntity saved = communityRepository.saveAndFlush(community);

        final UserIdentity user = UserIdentity.from(caller);
        moderationAuditService.recordAudit(new ModerationAuditEntry(
                cohortId,
                user,
                CommunityRole.ADMIN,
                action,
                ModerationAuditLogEntity.TARGET_TYPE_COMMUNITY,
                cohortId,
                request.reason(),
                Map.of(FIELD_STATUS, previousStatus),
                Map.of(FIELD_STATUS, targetStatus)
        ));

        return toDetailResponse(saved);
    }

    /**
     * Reprovisions or synchronizes a cohort community with up-to-date tpi-course metadata.
     *
     * @param cohortId unique identifier of the cohort
     * @param request optional reason for the reprovisioning action
     * @param caller gateway principal of the administrator
     * @return updated community detail
     */
    @Transactional
    public AdminCommunityDetailResponse reprovision(final UUID cohortId,
                                                    final AdminReprovisionRequest request,
                                                    final GatewayPrincipal caller) {
        final UUID callerOrg = organizationPolicy.forPerson(caller);
        final CohortCommunityEntity community = communityRepository.findByCohortId(cohortId).orElse(null);

        final String previousName;
        final String newName;
        final CohortCommunityEntity saved;
        if (community != null) {
            organizationPolicy.requirePersonOwns(UserIdentity.from(caller), community.getOrganizationId());
            previousName = community.getName();
            final CourseClient.CourseCohort cohort = courseClient.getCohort(cohortId, callerOrg);
            if (cohort.organizationId() != null) {
                organizationPolicy.requireMatches(callerOrg, cohort.organizationId());
            }
            newName = resolveCommunityName(cohort);
            community.setName(newName);
            community.setCourseBaseId(cohort.courseBaseId());
            saved = communityRepository.saveAndFlush(community);
        } else {
            previousName = null;
            saved = cohortCommunityService.ensureProvisioned(cohortId, callerOrg);
            newName = saved.getName();
        }

        final String reason = (request != null && request.reason() != null && !request.reason().isBlank())
                ? request.reason().trim()
                : "Reprovisionamiento manual por administrador";

        final UserIdentity user = UserIdentity.from(caller);
        moderationAuditService.recordAudit(new ModerationAuditEntry(
                cohortId,
                user,
                CommunityRole.ADMIN,
                ModerationAuditLogEntity.ACTION_REPROVISION_COMMUNITY,
                ModerationAuditLogEntity.TARGET_TYPE_COMMUNITY,
                cohortId,
                reason,
                previousName != null ? Map.of(FIELD_NAME, previousName) : Map.of(),
                Map.of(FIELD_NAME, newName)
        ));

        return toDetailResponse(saved);
    }

    private AdminCommunityDetailResponse toDetailResponse(final CohortCommunityEntity community) {
        final UUID cohortId = community.getCohortId();
        final String color = courseClient.getCohortColor(cohortId, community.getOrganizationId()).orElse(null);
        final Instant since = clock.instant().minus(ACTIVE_WINDOW);
        final CohortActivity activity = cohortStatsRepository.activity(cohortId, since);

        final long totalQuestions = activity.answeredQuestions() + activity.unansweredQuestions();
        final Double resolvedPct = totalQuestions == 0 ? null
                : Math.round(PCT_SCALE * activity.resolvedQuestions() / totalQuestions) / PCT_DECIMALS;

        return new AdminCommunityDetailResponse(
                community.getId(),
                community.getCohortId(),
                community.getOrganizationId(),
                community.getCourseBaseId(),
                community.getName(),
                community.getStatus(),
                community.getCreatedAt(),
                community.getArchivedAt(),
                color,
                activity.posts(),
                totalQuestions,
                activity.unansweredQuestions(),
                activity.openReports(),
                activity.activeParticipants(),
                activity.medianFirstResponseSeconds(),
                resolvedPct,
                activity.answersValidatedByTeacher()
        );
    }

    private Specification<CohortCommunityEntity> buildSpecification(final UUID organizationId,
                                                                    final AdminCommunityListRequest request) {
        return (root, query, builder) -> {
            final List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get("organizationId"), organizationId));

            if (request.status() != null) {
                predicates.add(builder.equal(root.get(FIELD_STATUS), request.status().name()));
            }

            final String term = request.searchTerm();
            if (!term.isEmpty()) {
                final String pattern = "%" + term.toLowerCase(Locale.ROOT) + "%";
                final Predicate nameLike = builder.like(builder.lower(root.get(FIELD_NAME)), pattern);
                final UUID parsedCohortUuid = tryParseUuid(term);
                if (parsedCohortUuid != null) {
                    final Predicate cohortEqual = builder.equal(root.get("cohortId"), parsedCohortUuid);
                    predicates.add(builder.or(nameLike, cohortEqual));
                } else {
                    predicates.add(nameLike);
                }
            }

            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static Sort buildSort(final AdminCommunityListRequest request) {
        final Sort.Direction direction = request.direction() == AdminCommunityListRequest.Direction.ASC
                ? Sort.Direction.ASC : Sort.Direction.DESC;
        final String property = switch (request.sort()) {
            case NAME -> FIELD_NAME;
            case STATUS -> FIELD_STATUS;
            case CREATED_AT -> "createdAt";
        };
        return Sort.by(direction, property);
    }

    private static String resolveCommunityName(final CourseClient.CourseCohort cohort) {
        if (cohort.displayName() != null && !cohort.displayName().isBlank()) {
            return cohort.displayName().trim();
        }
        if (cohort.courseBaseName() != null && !cohort.courseBaseName().isBlank()) {
            return cohort.courseBaseName().trim();
        }
        return FALLBACK_NAME;
    }

    private static UUID tryParseUuid(final String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
