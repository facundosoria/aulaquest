package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PlatformOrganizationSummaryRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ExportJobRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AsyncReportExportProcessor;
import ar.edu.utn.frc.tup.p4.reporting.services.CourseOrganizationVerifier;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Requests the ORGANIZATION_SUMMARY export of one organization.
 * An organization session exports its own one (org-reports permission);
 * the platform route exports any one (platform permission). The job is
 * stored under that organization, so its row-level security and file are its.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class OrganizationSummaryExportService {

    /** Role stored for a platform request; the worker rechecks it without organization. */
    public static final String PLATFORM_REQUESTER_ROLE = "PLATFORM_ADMIN";

    /** Message of a summary that has no course in its period. */
    static final String NO_COURSES_MESSAGE = "There are no courses in the period for this organization.";

    /** Message of a platform period with more courses than one summary prints. */
    static final String TOO_MANY_COURSES_MESSAGE =
            "The period has more than 200 courses; choose a shorter period.";

    /** Path of the organization session exports, without the job. */
    private static final String EXPORTS_PATH = "/api/backoffice/reports/exports/";

    /** Start of the path of the platform exports, before the organization. */
    private static final String PLATFORM_EXPORTS_PREFIX = "/api/backoffice/platform/organizations/";

    /** End of the path of the platform exports, after the organization. */
    private static final String PLATFORM_EXPORTS_SUFFIX = "/summary-exports/";

    /** End of the download path, after the job. */
    private static final String DOWNLOAD_SUFFIX = "/download";

    /** Legacy role of the organization reports, without enforced grants. */
    private static final String[] ORGANIZATION_REPORTS_LEGACY_ROLES = {"ADMIN"};

    /** Role stored for an administrator. */
    private static final String ADMIN_ROLE = "ADMIN";

    /** Role stored for a caller without one: it grants nothing. */
    private static final String NO_ROLE = "NONE";

    /** Prefix of the role authorities. */
    private static final String ROLE_PREFIX = "ROLE_";

    /** Repository of export jobs. */
    private final ExportJobRepository exportJobRepository;

    /** Background worker that builds the file. */
    private final AsyncReportExportProcessor asyncProcessor;

    /** Maps the saved job to the response. */
    private final ModelMapper modelMapper;

    /** Caller checks: authentication and the administrator role kept for legacy mode. */
    private final ExportAccessGuard accessGuard;

    /** Applies the row-level security scope of the organization the job belongs to. */
    private final TenantContext tenantContext;

    /** Checks that the organization exists in the lifecycle read model. */
    private final OrganizationStatusRepository organizationStatusRepository;

    /** Checks the org-reports permission of an organization session. */
    private final PermissionEvaluator permissionEvaluator;

    /** Names of the Gateway identity headers the check reads. */
    private final AuthzProperties authzProperties;

    /** Checks with course-service that the selected courses are the organization's. */
    private final CourseOrganizationVerifier courseVerifier;

    /** Opens the short transaction that stores the job, after the courses are verified. */
    private final PlatformTransactionManager transactionManager;

    /** Records summary acceptance under its target organization. */
    private final ExportAuditor exportAuditor;

    /**
     * Validates, verifies the courses (403 foreign, 503 unverifiable) before
     * any transaction opens, then stores the job and starts it after commit.
     * @param request ORGANIZATION_SUMMARY request, format PDF
     * @return the accepted job
     */
    public ExportJobResponseDto requestExport(final ExportRequestDto request) {
        final Authentication caller = accessGuard.currentCaller();
        final UUID sessionOrganization = OrganizationContext.currentOrganizationId()
                .orElseThrow(() -> new AccessDeniedException(
                        "A platform session requests the summary through the platform route"));
        requireOrganizationReports();
        if (request.getFormat() != ExportFormat.PDF) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "organization summary is available only as PDF");
        }
        final UUID organizationId = sessionOrganizationOf(sessionOrganization, request);
        final OrganizationSummaryFiltersDto summary = request.getOrganizationSummary();
        if (summary == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "organization_summary is mandatory for organization summary exports");
        }
        requireOrganization(organizationId);
        OrganizationSummaryRows.validate(summary, LocalDate.now(OrganizationSummaryRows.ZONE));
        final List<CourseSummaryItemDto> selected = OrganizationSummaryRows.select(summary);
        requireCourses(selected);
        // The front's courses are never trusted. Only what the PDF prints is
        // checked; one foreign course rejects the request.
        final List<CourseSummaryItemDto> verified = courseVerifier.requireAllInOrganization(selected, organizationId);
        // The job keeps the courses as their owner describes them; its dates may
        // move a course out of the period, so the selection is made again.
        final OrganizationSummaryFiltersDto stored = periodOf(summary.getFrom(), summary.getTo(), verified);
        final List<CourseSummaryItemDto> printed = OrganizationSummaryRows.select(stored);
        requireCourses(printed);
        stored.setCourses(printed);
        final UUID jobId = UUID.randomUUID();
        return store(buildJob(jobId, request.getLanguage(), caller.getName(), requesterRoleOf(caller),
                organizationId, stored, EXPORTS_PATH + jobId + DOWNLOAD_SUFFIX));
    }

    /**
     * Platform export of an organization's cohorts read from course-service.
     * @param organizationId organization of the route
     * @param request period and language
     * @return the accepted job
     */
    public ExportJobResponseDto requestPlatformExport(final UUID organizationId,
                                                      final PlatformOrganizationSummaryRequestDto request) {
        final Authentication caller = accessGuard.currentCaller();
        requirePlatformSession();
        requireOrganization(organizationId);
        final OrganizationSummaryFiltersDto period = periodOf(request.getFrom(), request.getTo(), List.of());
        OrganizationSummaryRows.validate(period, LocalDate.now(OrganizationSummaryRows.ZONE));
        final List<CourseSummaryItemDto> courses = courseVerifier.listOrganizationCoursesForPeriod(
                organizationId, request.getFrom(), request.getTo());
        final OrganizationSummaryFiltersDto stored = periodOf(request.getFrom(), request.getTo(), courses);
        final List<CourseSummaryItemDto> printed = OrganizationSummaryRows.select(stored);
        requireCourses(printed);
        if (printed.size() > OrganizationSummaryFiltersDto.MAX_COURSES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, TOO_MANY_COURSES_MESSAGE);
        }
        stored.setCourses(printed);
        final UUID jobId = UUID.randomUUID();
        return store(buildJob(jobId, request.getLanguage(), caller.getName(), PLATFORM_REQUESTER_ROLE,
                organizationId, stored, platformExportsPath(organizationId) + jobId + DOWNLOAD_SUFFIX));
    }

    /**
     * Path of the platform exports of an organization, without the job.
     * @param organizationId organization of the exports
     * @return the path, ending in a slash
     */
    public static String platformExportsPath(final UUID organizationId) {
        return PLATFORM_EXPORTS_PREFIX + organizationId + PLATFORM_EXPORTS_SUFFIX;
    }

    // Stores the job under its organization (RLS) and starts it after commit.
    private ExportJobResponseDto store(final ExportJob job) {
        final ExportJob saved = new TransactionTemplate(transactionManager).execute(status -> {
            tenantContext.apply(ReportScope.forOrganization(job.getOrganizationId()));
            final ExportJob persisted = exportJobRepository.save(job);
            exportAuditor.requested(persisted, null);
            dispatchAfterCommit(persisted.getId());
            return persisted;
        });
        return modelMapper.map(saved, ExportJobResponseDto.class);
    }

    private static OrganizationSummaryFiltersDto periodOf(final LocalDate from, final LocalDate to,
                                                          final List<CourseSummaryItemDto> courses) {
        return OrganizationSummaryFiltersDto.builder().from(from).to(to).courses(courses).build();
    }

    private void requireOrganization(final UUID organizationId) {
        if (!organizationStatusRepository.exists(organizationId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found: " + organizationId);
        }
    }

    // An organization session carries organization roles: in legacy mode its
    // ADMIN would pass the platform permission, so the route is platform only.
    private static void requirePlatformSession() {
        if (OrganizationContext.currentOrganizationId().isPresent()) {
            throw new AccessDeniedException("The platform summary export needs a platform session");
        }
    }

    private static void requireCourses(final List<CourseSummaryItemDto> courses) {
        if (courses.isEmpty()) {
            throw new BusinessRuleViolationException(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, Map.of(),
                    NO_COURSES_MESSAGE);
        }
    }

    // Every course of the organization: the org-reports permission,
    // not only the export permission of the endpoint.
    private void requireOrganizationReports() {
        final AuthzIdentity identity = AuthzIdentity.current(authzProperties.getHeaders());
        try {
            permissionEvaluator.require(identity, BackofficePermissions.ORGANIZATION_REPORTS_READ,
                    ORGANIZATION_REPORTS_LEGACY_ROLES);
        } catch (PermissionDeniedException denied) {
            throw new AccessDeniedException("The organization summary needs the organization reports permission",
                    denied);
        }
    }

    // The token names it; the request may repeat it, never change it.
    private static UUID sessionOrganizationOf(final UUID sessionOrganization, final ExportRequestDto request) {
        final UUID requested = request.getOrganizationId();
        if (requested != null && !requested.equals(sessionOrganization)) {
            throw new BackofficeException(HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_MISMATCH,
                    Map.of("field", OrganizationContext.ORGANIZATION_QUERY_PARAM),
                    "organization_id does not match the organization context");
        }
        return sessionOrganization;
    }

    // The worker rechecks the requester with this role in legacy mode.
    private String requesterRoleOf(final Authentication caller) {
        if (accessGuard.isAdmin(caller)) {
            return ADMIN_ROLE;
        }
        return caller.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority != null && authority.startsWith(ROLE_PREFIX))
                .map(authority -> authority.substring(ROLE_PREFIX.length()))
                .findFirst()
                .orElse(NO_ROLE);
    }

    private static ExportJob buildJob(final UUID jobId, final String language, final String requesterId,
                                      final String requesterRole, final UUID organizationId,
                                      final OrganizationSummaryFiltersDto summary, final String downloadUrl) {
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        final ExportJob job = new ExportJob();
        job.setId(jobId);
        job.setRequesterId(requesterId);
        job.setRequesterRole(requesterRole);
        job.setOrganizationId(organizationId);
        job.setCourseId(null);
        job.setExportType(ExportType.ORGANIZATION_SUMMARY);
        job.setFormat(ExportFormat.PDF);
        job.setStatus(ExportStatus.PENDING);
        job.setDownloadUrl(downloadUrl);
        job.setExpiresAt(now.plusHours(ExportJob.EXPIRATION_HOURS));
        job.setCreatedAt(now);
        job.setLanguage(ReportTexts.normalize(language));
        job.setFilters(OrganizationSummaryColumn.toColumn(summary));
        job.setReportDefinition(null);
        return job;
    }

    private void dispatchAfterCommit(final UUID jobId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            asyncProcessor.processExportAsync(jobId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                asyncProcessor.processExportAsync(jobId);
            }
        });
    }
}
