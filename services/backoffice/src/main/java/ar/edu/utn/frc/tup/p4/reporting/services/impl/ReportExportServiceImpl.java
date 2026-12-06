package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportDownloadDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobSummaryProjection;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ExportJobRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AsyncReportExportProcessor;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportExportService;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Service implementation orchestrating asynchronous exports and downloads.
 * The platform summary reads share the lookup, expiry and file of the
 * tenant ones, so they stay here instead of copying them.
 */
@SuppressWarnings("PMD.GodClass")
@Service
@Slf4j
@RequiredArgsConstructor
public class ReportExportServiceImpl implements ReportExportService {

    /** Parameter name for export job identifier. */
    private static final String JOB_ID_PARAM = "jobId";

    /** Repository for managing export job entities. */
    private final ExportJobRepository exportJobRepository;

    /** Background processor for async export execution. */
    private final AsyncReportExportProcessor asyncProcessor;

    /** Optional resolver for row-level security course scope. */
    private final Optional<ReportScopeResolver> reportScopeResolver;

    /** Injected ModelMapper for DTO conversion. */
    private final ModelMapper modelMapper;

    /** Caller checks: authentication, ADMIN role and job ownership. */
    private final ExportAccessGuard accessGuard;

    /** Applies organization row-level security to job metadata and files. */
    private final TenantContext tenantContext;

    /** Purges expired file content in a committed organization-scoped transaction. */
    private final ExpiredExportContentPurger expiredExportContentPurger;

    /** Writer of each export format, which knows its Content-Type. */
    private final ExportFileWriters fileWriters;

    /** Checks the filters of an audit export and keeps them in the job. */
    private final AuditExportFilterCodec filterCodec;

    /** Resolves the report definition of a dynamic export for its job. */
    private final DynamicExportDefinitionCodec definitionCodec;

    /** Refuses a report with no rows before its job is created. */
    private final ExportDataPrecheck dataPrecheck;

    /** Records acceptance within the job creation transaction. */
    private final ExportAuditor exportAuditor;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ExportJobResponseDto requestExport(final ExportRequestDto request) {
        if (request == null || request.getExportType() == null) {
            throw new IllegalArgumentException("Export request and export_type must not be null");
        }
        final ExportType type = request.getExportType();
        if (type == ExportType.ORGANIZATION_SUMMARY) {
            // Its own flow: OrganizationSummaryExportService.
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "ORGANIZATION_SUMMARY is requested through the organization summary flow");
        }
        if (type == ExportType.AI_CONSUMPTION_METRICS) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, ReportDatasetFormatter.AI_NOT_AVAILABLE);
        }

        final Authentication caller = accessGuard.currentCaller();
        final UUID organizationId = OrganizationContext.requireOrganizationId();
        final String requesterId = caller.getName();
        final boolean isAdmin = accessGuard.isAdmin(caller);
        final String requesterRole = isAdmin ? "ADMIN" : "PROFESSOR";
        // A dynamic export takes its course from its definition;
        // the definition is null for every other type.
        final ReportConfigDto definition = definitionCodec.resolve(type, request, requesterId);
        final String courseId = definition != null
                ? definition.getCourseId() : resolveCourseId(type, request.getCourseId());

        validateTypeAccess(type, isAdmin, courseId);
        filterCodec.check(type, request.getFilters());
        validateScope(isAdmin, courseId);
        dataPrecheck.requireData(type, courseId, organizationId,
                filterCodec.toFilter(filterCodec.toColumn(request.getFilters())), definition);

        tenantContext.apply(ReportScope.forOrganization(organizationId));
        final ExportJob job = buildInitialJob(request, requesterId, requesterRole, courseId, organizationId, definition);
        final ExportJob savedJob = exportJobRepository.save(job);
        exportAuditor.requested(savedJob, request);
        dispatchAfterCommit(savedJob.getId());

        return modelMapper.map(savedJob, ExportJobResponseDto.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ExportJobResponseDto getExportJob(final UUID jobId) {
        final UUID organizationId = OrganizationContext.requireOrganizationId();
        final ExportJobSummaryProjection summary = findSummary(organizationId, jobId);
        accessGuard.checkJobAccess(summary.getRequesterId(), accessGuard.currentCaller());
        checkAndApplyProjectionExpiration(summary);

        return mapProjectionToDto(summary);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ExportDownloadDto downloadExport(final UUID jobId) {
        final UUID organizationId = OrganizationContext.requireOrganizationId();
        final ExportJob job = findJob(organizationId, jobId);
        accessGuard.checkJobAccess(job.getRequesterId(), accessGuard.currentCaller());
        return fileOf(job, organizationId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ExportJobResponseDto getPlatformSummaryJob(final UUID organizationId, final UUID jobId) {
        final ExportJobSummaryProjection summary = findSummary(organizationId, jobId);
        requirePlatformSummaryOf(summary.getExportType(), summary.getRequesterRole(), summary.getRequesterId(), jobId);
        checkAndApplyProjectionExpiration(summary);
        return mapProjectionToDto(summary);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public ExportDownloadDto downloadPlatformSummary(final UUID organizationId, final UUID jobId) {
        final ExportJob job = findJob(organizationId, jobId);
        requirePlatformSummaryOf(job.getExportType(), job.getRequesterRole(), job.getRequesterId(), jobId);
        return fileOf(job, organizationId);
    }

    private ExportJobSummaryProjection findSummary(final UUID organizationId, final UUID jobId) {
        tenantContext.apply(ReportScope.forOrganization(organizationId));
        return exportJobRepository.findSummaryByIdAndOrganizationId(jobId, organizationId)
                .orElseThrow(() -> notFound(jobId));
    }

    private ExportJob findJob(final UUID organizationId, final UUID jobId) {
        tenantContext.apply(ReportScope.forOrganization(organizationId));
        return exportJobRepository.findByIdAndOrganizationId(jobId, organizationId)
                .orElseThrow(() -> notFound(jobId));
    }

    // The platform route serves only the summaries the caller asked for from
    // the platform: no ADMIN bypass, and any other job reads as missing.
    private void requirePlatformSummaryOf(final ExportType type, final String requesterRole,
                                          final String requesterId, final UUID jobId) {
        final boolean own = type == ExportType.ORGANIZATION_SUMMARY
                && OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE.equals(requesterRole)
                && accessGuard.currentCaller().getName().equals(requesterId);
        if (!own) {
            throw notFound(jobId);
        }
    }

    private static ResourceNotFoundException notFound(final UUID jobId) {
        return new ResourceNotFoundException(BackofficeErrorCode.BACKOFFICE_EXPORT_NOT_FOUND,
                Map.of(JOB_ID_PARAM, String.valueOf(jobId)), "Export job not found: " + jobId);
    }

    private ExportDownloadDto fileOf(final ExportJob job, final UUID organizationId) {
        final UUID jobId = job.getId();
        if (job.getExpiresAt().isBefore(OffsetDateTime.now(ZoneOffset.UTC))) {
            expiredExportContentPurger.purge(job.getId(), organizationId);
            throw new BackofficeException(HttpStatus.GONE, BackofficeErrorCode.BACKOFFICE_EXPORT_EXPIRED,
                    Map.of(JOB_ID_PARAM, String.valueOf(jobId)), "Export download link has expired");
        }

        if (job.getStatus() != ExportStatus.COMPLETED || job.getFileContent() == null) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.BACKOFFICE_EXPORT_NOT_READY,
                    Map.of(JOB_ID_PARAM, String.valueOf(jobId), "status", job.getStatus().name()),
                    "Export is not ready for download");
        }

        return ExportDownloadDto.builder()
                .fileName(job.getFileName())
                .contentType(fileWriters.writerFor(job.getFormat()).contentType())
                .content(job.getFileContent())
                .build();
    }

    private static String resolveCourseId(final ExportType type, final String requestedCourseId) {
        if (type == ExportType.PARAMETERS_AUDIT || !StringUtils.hasText(requestedCourseId)) {
            return null;
        }
        return requestedCourseId.trim();
    }

    private static void validateTypeAccess(final ExportType type, final boolean isAdmin, final String courseId) {
        final boolean courseScoped = type == ExportType.COHORT_SUMMARY
                || type == ExportType.TEACHER_PANEL
                || type == ExportType.STUDENTS_AT_RISK;
        if (courseScoped && courseId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Course ID is mandatory for cohort, panel, and students at risk reports");
        }
        if (type == ExportType.PARAMETERS_AUDIT && !isAdmin) {
            throw new AccessDeniedException("Only administrators can export parameters audit");
        }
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

    private void validateScope(final boolean isAdmin, final String courseId) {
        if (reportScopeResolver.isPresent()) {
            reportScopeResolver.get().resolve(courseId);
        } else if (!isAdmin && (courseId == null || courseId.isBlank())) {
            throw new AccessDeniedException("Course ID is required for non-admin export requests");
        }
    }

    private ExportJob buildInitialJob(final ExportRequestDto request,
                                      final String requesterId,
                                      final String requesterRole,
                                      final String courseId,
                                      final UUID organizationId,
                                      final ReportConfigDto definition) {
        final ExportFormat format = request.getFormat() != null ? request.getFormat() : ExportFormat.CSV;
        final UUID jobId = UUID.randomUUID();
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        final OffsetDateTime expiresAt = now.plusHours(ExportJob.EXPIRATION_HOURS);
        final String downloadUrl = "/api/backoffice/reports/exports/" + jobId + "/download";

        final ExportJob job = new ExportJob();
        job.setId(jobId);
        job.setRequesterId(requesterId);
        job.setRequesterRole(requesterRole);
        job.setOrganizationId(organizationId);
        job.setCourseId(courseId);
        job.setExportType(request.getExportType());
        job.setFormat(format);
        job.setStatus(ExportStatus.PENDING);
        job.setDownloadUrl(downloadUrl);
        job.setExpiresAt(expiresAt);
        job.setCreatedAt(now);
        job.setLanguage(ReportTexts.normalize(request.getLanguage()));
        job.setFilters(filterCodec.toColumn(request.getFilters()));
        job.setReportDefinition(definitionCodec.toColumn(definition));
        return job;
    }

    private void checkAndApplyProjectionExpiration(final ExportJobSummaryProjection summary) {
        if (summary.getExpiresAt().isBefore(OffsetDateTime.now(ZoneOffset.UTC))
                && summary.getStatus() != ExportStatus.EXPIRED) {
            exportJobRepository.updateStatus(summary.getId(), ExportStatus.EXPIRED);
        }
    }

    private ExportJobResponseDto mapProjectionToDto(final ExportJobSummaryProjection summary) {
        final ExportStatus currentStatus = summary.getExpiresAt().isBefore(OffsetDateTime.now(ZoneOffset.UTC))
                ? ExportStatus.EXPIRED : summary.getStatus();

        String errorCode = null;
        Map<String, Object> errorParams = null;
        if (currentStatus == ExportStatus.FAILED) {
            errorCode = BackofficeErrorCode.BACKOFFICE_EXPORT_FAILED.name();
            errorParams = Collections.emptyMap();
        }

        return ExportJobResponseDto.builder()
                .jobId(summary.getId())
                .status(currentStatus)
                .exportType(summary.getExportType())
                .format(summary.getFormat())
                .courseId(summary.getCourseId())
                .downloadUrl(summary.getDownloadUrl())
                .expiresAt(summary.getExpiresAt())
                .createdAt(summary.getCreatedAt())
                .completedAt(summary.getCompletedAt())
                .errorMessage(summary.getErrorMessage())
                .errorCode(errorCode)
                .errorParams(errorParams)
                .build();
    }
}
