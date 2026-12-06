package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportReason;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.CreateReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentReportJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Domain service creating content reports while enforcing cohort, validation and
 * anti-duplication rules.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReportService {

    /** Name of the unique index that allows one pending report per reporter and target. */
    private static final String PENDING_REPORT_INDEX = "uq_content_reports_one_pending";

    /** Issue reports JPA repository. */
    private final ContentReportJpaRepository contentReportJpaRepository;

    /** Cohort community repository, used to read the read-only flag. */
    private final CohortCommunityJpaRepository cohortCommunityJpaRepository;

    /** Resolves the effective cohort role of the reporter. */
    private final CohortPermissionService permissionService;

    /** Cohort of the reported content. */
    private final ReportTargetCohorts targetCohorts;

    /** Starts the write transaction once the membership has been resolved. */
    private final TransactionTemplate transaction;

    /** Organization policy used to scope reports to their owning cohort. */
    private final OrganizationPolicy organizationPolicy;

    /** Notifies the moderators when the pending queue stops being empty. */
    private final ReportCreatedNotices notices;

    /**
     * Constructs the service with its domain dependencies.
     *
     * @param pContentReportRepo content report repository
     * @param pCohortCommunityRepo cohort community repository
     * @param pPermissionService effective cohort role of the reporter
     * @param pTargetCohorts cohort and read rules of the reported content
     * @param pTransactionManager shared database transaction manager
     * @param pOrganizationPolicy organization policy used for report ownership
     * @param pNotices notices to the moderators of the cohort
     */
    @Autowired
    public ReportService(final ContentReportJpaRepository pContentReportRepo,
                         final CohortCommunityJpaRepository pCohortCommunityRepo,
                         final CohortPermissionService pPermissionService,
                         final ReportTargetCohorts pTargetCohorts,
                         final PlatformTransactionManager pTransactionManager,
                         final OrganizationPolicy pOrganizationPolicy,
                         final ReportCreatedNotices pNotices) {
        this.contentReportJpaRepository = pContentReportRepo;
        this.cohortCommunityJpaRepository = pCohortCommunityRepo;
        this.permissionService = pPermissionService;
        this.targetCohorts = pTargetCohorts;
        this.transaction = new TransactionTemplate(pTransactionManager);
        this.organizationPolicy = pOrganizationPolicy;
        this.notices = pNotices;
    }

    /**
     * Creates a service with the default organization policy for direct callers.
     *
     * @param pContentReportRepo content report repository
     * @param pCohortCommunityRepo cohort community repository
     * @param pPermissionService effective cohort role of the reporter
     * @param pTargetCohorts cohort and read rules of the reported content
     * @param pTransactionManager shared database transaction manager
     * @param pNotices notices to the moderators of the cohort
     */
    public ReportService(final ContentReportJpaRepository pContentReportRepo,
                         final CohortCommunityJpaRepository pCohortCommunityRepo,
                         final CohortPermissionService pPermissionService,
                         final ReportTargetCohorts pTargetCohorts,
                         final PlatformTransactionManager pTransactionManager,
                         final ReportCreatedNotices pNotices) {
        this(pContentReportRepo, pCohortCommunityRepo, pPermissionService, pTargetCohorts, pTransactionManager,
                new OrganizationPolicy(), pNotices);
    }

    /**
     * Creates a pending report for a piece of content of a cohort. The membership is a call to
     * tpi-course, so it is checked before the write transaction opens; everything that depends on
     * the database is checked inside it, after the membership, as it was before.
     *
     * @param cohortId identifier of the cohort the content belongs to
     * @param request report submission payload
     * @param user authenticated user identity
     * @return the created report in PENDING state
     */
    public ReportResponse createReport(final UUID cohortId, final CreateReportRequest request, final UserIdentity user) {
        if (user == null || user.userId() == null) {
            throw CommunityException.accessDenied("Identidad de usuario requerida");
        }

        final UUID organizationId = requireWritableCommunity(cohortId, user);

        UserIdentity reporter = user;
        if (!user.bypassesCohortMembership()) {
            final CommunityRole role = permissionService.resolveRole(cohortId, user);
            if (!role.hasAccess()) {
                throw CommunityException.accessDenied("No eres miembro de la cohorte");
            }
            reporter = user.withRole(role.name());
        }
        // Reporting content the reporter cannot open must not confirm that it exists.
        targetCohorts.requireReadable(request.targetType(), request.targetId(), reporter);

        final Set<UUID> recipients = notices.recipientsOfNextReport(cohortId, organizationId);
        return transaction.execute(ignored -> store(cohortId, request, user, recipients));
    }

    private ReportResponse store(final UUID cohortId, final CreateReportRequest request, final UserIdentity user,
                                 final Set<UUID> recipients) {
        // The community may have turned read-only while the membership was being resolved.
        requireWritableCommunity(cohortId, user);

        final String description = trimmedOrNull(request.description());
        if (request.reason() == ReportReason.OTHER && description == null) {
            throw CommunityException.validationFailed("description es obligatoria cuando reason es OTHER");
        }

        targetCohorts.requireInCohort(cohortId, request.targetType(), request.targetId());

        final String targetType = request.targetType().name();
        final boolean alreadyReported = contentReportJpaRepository
                .existsByReporterUserIdAndTargetTypeAndTargetIdAndStatus(
                        user.userId(), targetType, request.targetId(), ContentReportEntity.STATUS_PENDING);
        if (alreadyReported) {
            throw CommunityException.conflict("Ya reportaste este contenido");
        }

        final ContentReportEntity report = new ContentReportEntity();
        report.setId(UUID.randomUUID());
        report.setCohortId(cohortId);
        report.setTargetType(targetType);
        report.setTargetId(request.targetId());
        report.setReporterUserId(user.userId());
        report.setReason(request.reason().name());
        report.setDescription(description);
        report.setStatus(ContentReportEntity.STATUS_PENDING);
        report.setCreatedAt(Instant.now());
        saveOrConflict(report);
        notices.publish(report, recipients);

        return new ReportResponse(report.getId(), report.getCohortId(), report.getTargetType(),
                report.getTargetId(), report.getReason(), report.getDescription(), report.getStatus(),
                report.getCreatedAt());
    }

    // The unique index on pending reports is the guarantee; the check above only gives the clearer error.
    private void saveOrConflict(final ContentReportEntity report) {
        boolean duplicate = false;
        try {
            contentReportJpaRepository.saveAndFlush(report);
        } catch (final DataIntegrityViolationException e) {
            duplicate = String.valueOf(e.getMostSpecificCause().getMessage()).contains(PENDING_REPORT_INDEX);
            if (!duplicate) {
                throw e;
            }
        }
        if (duplicate) {
            throw CommunityException.conflict("Ya reportaste este contenido");
        }
    }

    // Returns the community's persisted organization, the only trusted source for downstream calls.
    private UUID requireWritableCommunity(final UUID cohortId, final UserIdentity user) {
        final CohortCommunityEntity community = cohortCommunityJpaRepository.findByCohortId(cohortId)
                .orElseThrow(() -> CommunityException.notFound("Resource not found"));
        organizationPolicy.requirePersonOwns(user, community.getOrganizationId());
        if (community.isReadOnly()) {
            throw CommunityException.communityReadOnly("La comunidad es de solo lectura");
        }
        return community.getOrganizationId();
    }

    private static String trimmedOrNull(final String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
