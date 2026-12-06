package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportSearchTerm;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ResolveReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentReportJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Domain service behind the moderation tray: lists the reports of a cohort by
 * status and resolves them as RESOLVED or DISMISSED. Listing and resolving are
 * authorized by the D8 matrix through {@code MANAGE_REPORTS}.
 */
// GodClass: the tray lists, searches, filters by readability and resolves in one place, like
// AttachmentService and PostEditService.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
@Service
public class ReportModerationService {

    /** Answer for a report that is missing or that the caller cannot read. */
    private static final String REPORT_NOT_FOUND = "Reporte no encontrado";

    /** Lifecycle notification publisher. */
    private final CommunityActivityPublisher notifications;

    /** Content reports JPA repository. */
    private final ContentReportJpaRepository reports;

    /** Cohort community repository, used to tell a missing cohort from a forbidden one. */
    private final CohortCommunityJpaRepository communities;

    /** Cohort authorization guard. */
    private final CohortAccessGuard accessGuard;

    /** Cohort permission service, owner of the read-only check. */
    private final CohortPermissionService permissionService;

    /** Target summary service. */
    private final ReportTargetSummaryService targetSummaryService;

    /** Audit trail, where a dismissed report leaves its row in the transaction of the decision. */
    private final ModerationAuditService auditService;

    /** Starts the write transaction once the moderator role has been resolved. */
    private final TransactionTemplate transaction;

    /**
     * Constructs the service with its domain dependencies.
     *
     * @param pReports content report repository
     * @param pCommunities cohort community repository
     * @param pAccessGuard cohort authorization guard
     * @param pPermissionService cohort permission service
     * @param pTargetSummaryService target summary service
     * @param pNotifications lifecycle notification publisher
     * @param pAuditService moderation audit trail
     * @param pTransactionManager shared database transaction manager
     */
    public ReportModerationService(final ContentReportJpaRepository pReports,
                                   final CohortCommunityJpaRepository pCommunities,
                                   final CohortAccessGuard pAccessGuard,
                                   final CohortPermissionService pPermissionService,
                                   final ReportTargetSummaryService pTargetSummaryService,
                                   final CommunityActivityPublisher pNotifications,
                                   final ModerationAuditService pAuditService,
                                   final PlatformTransactionManager pTransactionManager) {
        this.notifications = pNotifications;
        this.auditService = pAuditService;
        this.reports = pReports;
        this.communities = pCommunities;
        this.accessGuard = pAccessGuard;
        this.permissionService = pPermissionService;
        this.targetSummaryService = pTargetSummaryService;
        this.transaction = new TransactionTemplate(pTransactionManager);
    }

    /**
     * Lists one page of the reports of a cohort in the requested status, newest
     * first, each with a summary of the reported content. A search term narrows the
     * page to the reports it matches, and the total then counts only those.
     *
     * @param cohortId cohort whose tray is listed
     * @param request validated query parameters
     * @param caller gateway identity
     * @return the page of reports and the total in that status
     */
    public ReportPageResponse list(final UUID cohortId, final ReportListRequest request,
                                   final GatewayPrincipal caller) {
        if (communities.findByCohortId(cohortId).isEmpty()) {
            throw CommunityException.notFound("Comunidad no encontrada");
        }
        final CommunityRole role = accessGuard.require(cohortId, caller, CohortPermission.MANAGE_REPORTS);

        final ReportSearchTerm term = ReportSearchTerm.parse(request.searchTerm());
        final List<ContentReportEntity> stored = reports.findByCohortIdAndStatusOrderByCreatedAtDesc(
                cohortId, request.status().name());
        final Map<String, ReportTargetSummaryService.TargetSnapshot> targets = targetSummaryService.resolveTargets(stored);
        final List<ContentReportEntity> candidates = readableBy(stored, targets, caller, role);
        final Map<UUID, AuthorSummary> authors = targetSummaryService.resolveAuthors(candidates, targets);
        final List<ContentReportEntity> matched = candidates.stream()
                .filter(report -> matches(report, targets, authors, term))
                .toList();
        final List<ReportItemResponse> items = pageOf(matched, request).stream()
                .map(report -> targetSummaryService.toItem(report,
                        targets.get(ReportTargetSummaryService.targetKey(report.getTargetType(), report.getTargetId())),
                        authors))
                .toList();
        return new ReportPageResponse(items, request.page(), request.size(), matched.size());
    }

    /**
     * Cuts the requested page out of the already filtered, newest-first reports, since the
     * names and dates a term matches are resolved after the query and cannot be paginated by it.
     *
     * @param matched reports that match the term, newest first
     * @param request validated query parameters
     * @return the slice of the requested page
     */
    private static List<ContentReportEntity> pageOf(final List<ContentReportEntity> matched,
                                                    final ReportListRequest request) {
        final int from = Math.min(request.page() * request.size(), matched.size());
        final int to = Math.min(from + request.size(), matched.size());
        return matched.subList(from, to);
    }

    /**
     * Tells whether a report of the page matches the search term: it matches when the term is
     * part of the date or the time the tray shows for the report (filed or reviewed), or part
     * of the text columns and the resolved names.
     *
     * @param report report of the page
     * @param targets target snapshots of the page
     * @param authors author summaries of the page
     * @param term search term typed in the tray
     * @return true when the report must be shown
     */
    private boolean matches(final ContentReportEntity report,
                            final Map<String, ReportTargetSummaryService.TargetSnapshot> targets,
                            final Map<UUID, AuthorSummary> authors,
                            final ReportSearchTerm term) {
        if (term.isEmpty()) {
            return true;
        }
        if (term.matchesInstant(report.getCreatedAt()) || term.matchesInstant(report.getReviewedAt())) {
            return true;
        }
        final ReportTargetSummaryService.TargetSnapshot target =
                targets.get(ReportTargetSummaryService.targetKey(report.getTargetType(), report.getTargetId()));
        final AuthorSummary reporter = report.getReporterUserId() == null ? null : authors.get(report.getReporterUserId());
        final AuthorSummary targetAuthor = target == null || target.authorUserId() == null
                ? null : authors.get(target.authorUserId());
        return textMatches(term.needle(),
                report.getReason(),
                report.getDescription(),
                report.getResolutionNotes(),
                report.getTargetType(),
                report.getStatus(),
                reporter == null ? null : reporter.displayName(),
                targetAuthor == null ? null : targetAuthor.displayName(),
                target == null ? null : target.excerpt());
    }

    private static boolean textMatches(final String needle, final String... fields) {
        for (final String field : fields) {
            if (field != null && field.toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves a pending report as RESOLVED or DISMISSED, stamping the moderator,
     * the instant and the mandatory notes. A report can only leave PENDING once.
     * The other pending reports of the same content close in the same transaction with
     * the same status, notes, moderator and instant: one decision on a piece of content
     * answers every report filed against it, so none is left pending on a settled thread.
     * A DISMISSED decision also leaves one DISMISS_REPORT audit row, in that same transaction.
     * The moderator role is a call to tpi-course and the names of the tray item are a call to
     * users-service, so the first is resolved before the write transaction opens and the second
     * after it commits; the state the decision depends on is checked again inside it.
     *
     * @param reportId identifier of the report to resolve
     * @param request resolution status and notes
     * @param caller gateway identity
     * @return the resolved report as shown by the tray
     */
    public ReportItemResponse resolve(final UUID reportId, final ResolveReportRequest request,
                                      final GatewayPrincipal caller) {
        final ContentReportEntity snapshot = findReport(reportId);
        final CommunityRole role = accessGuard.require(snapshot.getCohortId(), caller, CohortPermission.MANAGE_REPORTS);
        if (role == CommunityRole.STUDENT_MODERATOR
                && readableBy(List.of(snapshot), targetSummaryService.resolveTargets(List.of(snapshot)), caller, role)
                        .isEmpty()) {
            throw CommunityException.notFound(REPORT_NOT_FOUND);
        }
        permissionService.checkCommunityNotReadOnly(snapshot.getCohortId());
        requireResolvable(snapshot, request);

        final ContentReportEntity resolved = transaction.execute(
                ignored -> storeResolution(reportId, snapshot.getCohortId(), request, caller, role));

        final Map<String, ReportTargetSummaryService.TargetSnapshot> targets = targetSummaryService.resolveTargets(List.of(resolved));
        final Map<UUID, AuthorSummary> authors = targetSummaryService.resolveAuthors(List.of(resolved), targets);
        return targetSummaryService.toItem(resolved,
                targets.get(ReportTargetSummaryService.targetKey(resolved.getTargetType(), resolved.getTargetId())),
                authors);
    }

    private ContentReportEntity storeResolution(final UUID reportId, final UUID cohortId,
                                                final ResolveReportRequest request, final GatewayPrincipal caller,
                                                final CommunityRole role) {
        communities.findByCohortIdForUpdate(cohortId);
        final ContentReportEntity report = findReport(reportId);
        CohortPermissionService.requireSameCohort(cohortId, report.getCohortId());
        permissionService.checkCommunityNotReadOnly(cohortId);
        requireResolvable(report, request);

        final Instant reviewedAt = Instant.now();
        final String notes = request.resolutionNotes().strip();
        close(report, request.status().name(), caller.userId(), reviewedAt, notes);
        reports.save(report);
        notifications.reportReviewed(report, caller.userId());
        final List<UUID> closedWithIt = closeOtherPendingReportsOfTheTarget(
                report, request.status().name(), caller.userId(), reviewedAt, notes);
        if (request.status() == ReportStatus.DISMISSED) {
            auditDismissal(report, role, caller, notes, closedWithIt);
        }
        return report;
    }

    /**
     * Leaves the one audit row of a dismissal, however many reports the decision closed. Actions on the
     * content audit from the moderation action applier; this is only for the decision taken in the tray.
     *
     * @param report report the decision was taken on
     * @param role community role the moderator holds in the cohort
     * @param caller gateway identity
     * @param notes resolution notes, the reason of the row
     * @param closedWithIt ids of the other pending reports the decision closed
     */
    private void auditDismissal(final ContentReportEntity report, final CommunityRole role,
                                final GatewayPrincipal caller, final String notes, final List<UUID> closedWithIt) {
        final Map<String, Object> before = new LinkedHashMap<>();
        before.put("report_id", report.getId());
        before.put("status", ContentReportEntity.STATUS_PENDING);
        final Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", ReportStatus.DISMISSED.name());
        if (!closedWithIt.isEmpty()) {
            after.put("closed_report_ids", closedWithIt);
        }
        auditService.recordAudit(new ModerationAuditEntry(
                report.getCohortId(), UserIdentity.from(caller), role,
                ModerationAuditLogEntity.ACTION_DISMISS_REPORT,
                report.getTargetType(), report.getTargetId(), notes, before, after));
    }

    // Moderating takes reading: a student moderator only gets the reports whose content they can open.
    private List<ContentReportEntity> readableBy(final List<ContentReportEntity> candidates,
                                                 final Map<String, ReportTargetSummaryService.TargetSnapshot> targets,
                                                 final GatewayPrincipal caller, final CommunityRole role) {
        return role == CommunityRole.STUDENT_MODERATOR
                ? targetSummaryService.readableBy(candidates, targets, UserIdentity.from(caller).withRole(role.name()))
                : candidates;
    }

    private ContentReportEntity findReport(final UUID reportId) {
        return reports.findById(reportId)
                .orElseThrow(() -> CommunityException.notFound(REPORT_NOT_FOUND));
    }

    private static void requireResolvable(final ContentReportEntity report, final ResolveReportRequest request) {
        if (!ContentReportEntity.STATUS_PENDING.equals(report.getStatus())) {
            throw CommunityException.conflict("El reporte ya fue resuelto");
        }
        if (request.status() == ReportStatus.PENDING) {
            throw CommunityException.validationFailed("status debe ser RESOLVED o DISMISSED");
        }
    }

    /**
     * Closes the report linked to a moderation action with the given outcome
     * (RESOLVED when the content stayed hidden, DISMISSED when it was restored
     * and the report did not hold), leaving the moderation reason as the
     * resolution notes. The report must belong to the moderated cohort and
     * point at the moderated content, so an action can never close an
     * unrelated report. A report that already left PENDING is returned
     * untouched: a moderation action never rewrites a decision. Every other
     * pending report of the same content closes with the action, with the same
     * outcome, notes, moderator and instant.
     *
     * @param reportId identifier of the report linked to the action
     * @param targetType kind of content the action was applied to
     * @param targetId identifier of the content the action was applied to
     * @param authorization cohort of the moderated content and role the moderator holds in it
     * @param resolutionNotes explanation used as resolution notes
     * @param outcome final status for the report, RESOLVED or DISMISSED
     * @param caller gateway identity
     * @return the status of the report after the action
     */
    @Transactional
    public String resolveFromModeration(final UUID reportId,
                                        final ReportTargetType targetType,
                                        final UUID targetId,
                                        final ModerationAuthorization authorization,
                                        final String resolutionNotes,
                                        final ReportStatus outcome,
                                        final GatewayPrincipal caller) {
        if (reportId == null) {
            throw new IllegalArgumentException("reportId cannot be null");
        }
        if (outcome == null || outcome == ReportStatus.PENDING) {
            throw CommunityException.validationFailed("outcome must be RESOLVED or DISMISSED");
        }
        // Serializes the moderators of the cohort so each report notifies once. On PostgreSQL this is FOR NO KEY
        // UPDATE, which does not conflict with the key share that inserts referencing the community take, so
        // taking it after the content row (as every writer does) cannot deadlock with them. Pinned by
        // ModerationCommunityLockIT.
        communities.findByCohortIdForUpdate(authorization.cohortId());
        final ContentReportEntity report = reports.findById(reportId)
                .orElseThrow(() -> CommunityException.notFound(REPORT_NOT_FOUND));
        if (!report.getCohortId().equals(authorization.cohortId())) {
            throw CommunityException.notFound(REPORT_NOT_FOUND);
        }
        final boolean sameTarget = report.getTargetId().equals(targetId)
                && targetType.name().equals(report.getTargetType());
        if (!sameTarget) {
            throw CommunityException.validationFailed("report_id no corresponde a este contenido");
        }
        // The moderator's role was resolved before the transaction opened; a remote call cannot run here.
        accessGuard.requireRole(authorization.role(), CohortPermission.MANAGE_REPORTS);
        permissionService.checkCommunityNotReadOnly(report.getCohortId());

        final Instant reviewedAt = Instant.now();
        final String notes = resolutionNotes == null ? "" : resolutionNotes.strip();
        if (ContentReportEntity.STATUS_PENDING.equals(report.getStatus())) {
            close(report, outcome.name(), caller.userId(), reviewedAt, notes);
            reports.save(report);
            notifications.reportReviewed(report, caller.userId());
        }
        closeOtherPendingReportsOfTheTarget(report, outcome.name(), caller.userId(), reviewedAt, notes);
        // The caller only needs the status; the names of the tray item would call users-service here.
        return report.getStatus();
    }

    /**
     * Closes every pending report of the content a report points at, apart from that report,
     * with the resolution of the decision just taken. Reports already reviewed are not
     * touched, and neither are reports of other content.
     *
     * @param decided report the decision was taken on, left out of the batch
     * @param status final status for the others, RESOLVED or DISMISSED
     * @param reviewerUserId moderator who took the decision
     * @param reviewedAt instant of the decision
     * @param notes resolution notes of the decision
     * @return ids of the reports closed with the decision, empty when there were none
     */
    private List<UUID> closeOtherPendingReportsOfTheTarget(final ContentReportEntity decided, final String status,
                                                     final UUID reviewerUserId, final Instant reviewedAt,
                                                     final String notes) {
        final List<ContentReportEntity> others = reports.findByCohortIdAndTargetTypeAndTargetIdAndStatus(
                        decided.getCohortId(), decided.getTargetType(), decided.getTargetId(),
                        ContentReportEntity.STATUS_PENDING).stream()
                .filter(other -> !other.getId().equals(decided.getId()))
                .toList();
        if (others.isEmpty()) {
            return List.of();
        }
        others.forEach(other -> close(other, status, reviewerUserId, reviewedAt, notes));
        reports.saveAll(others);
        others.forEach(other -> notifications.reportReviewed(other, reviewerUserId));
        return others.stream().map(ContentReportEntity::getId).toList();
    }

    private static void close(final ContentReportEntity report, final String status,
                              final UUID reviewerUserId, final Instant reviewedAt, final String notes) {
        report.setStatus(status);
        report.setReviewedByUserId(reviewerUserId);
        report.setReviewedAt(reviewedAt);
        report.setResolutionNotes(notes);
    }
}
