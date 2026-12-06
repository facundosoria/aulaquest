package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.configs.ExportNotificationProperties;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReadyEventPayload;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ExportJobRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AsyncReportExportProcessor;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileNames;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.OrganizationSummaryReportAssembler.ExternalContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Asynchronous worker executing report export jobs in the background.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AsyncReportExportProcessorImpl implements AsyncReportExportProcessor {

    /** DateTime formatter for file naming timestamps. */
    private static final DateTimeFormatter FILE_TS_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    /** Message stored on a failed job; the exception detail stays in the log. */
    private static final String GENERIC_FAILURE = "Export failed";

    /** Longest message a failed job can store: the size of its error_message column. */
    private static final int ERROR_MESSAGE_MAX_LENGTH = 500;

    /** Legacy role the requester is rechecked with. */
    private static final String ADMIN_ROLE = "ADMIN";

    /** Repository for managing export job entities. */
    private final ExportJobRepository exportJobRepository;

    /** Writer of each export format (CSV, PDF, XLSX). */
    private final ExportFileWriters fileWriters;

    /** Helper formatter for report datasets into tabular rows. */
    private final ReportDatasetFormatter datasetFormatter;

    /** Transactional outbox writer for platform domain events. */
    private final DomainEventOutbox domainEventOutbox;

    /** Platform transaction manager for demarcating short transactions. */
    private final PlatformTransactionManager transactionManager;

    /** Row level security scope of the reporting reads (#311, V20). */
    private final TenantContext tenantContext;

    /** Destination topic of the EXPORT_READY notifications. */
    private final ExportNotificationProperties notificationProperties;

    /** Reads back the filters an audit export stored. */
    private final AuditExportFilterCodec filterCodec;

    /** Revalidates the permission of the requester when the job runs. */
    private final PermissionEvaluator permissionEvaluator;

    /** Reads back the report definition a dynamic metrics export stored. */
    private final DynamicExportDefinitionCodec definitionCodec;

    /** Minimum people a survey needs to show its values (PAR-18). */
    private final MinimumSampleProvider minimumSampleProvider;

    /** Builds the title, logo and facts a report file shows around its table. */
    private final ExportReportMetaFactory reportMetaFactory;

    /** Enriches ORGANIZATION_SUMMARY exports with institutional KPIs and roster counts. */
    private final OrganizationSummaryReportAssembler organizationSummaryAssembler;

    /**
     * {@inheritDoc}
     */
    @Override
    @Async("exportTaskExecutor")
    public void processExportAsync(final UUID jobId) {
        final TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        // 1. Mark as PROCESSING in a short, isolated transaction
        final ExportJob job = tx.execute(status -> {
            tenantContext.applySystemScope();
            final Optional<ExportJob> optionalJob = exportJobRepository.findById(jobId);
            if (optionalJob.isEmpty()) {
                return null;
            }
            final ExportJob currentJob = optionalJob.get();
            currentJob.setStatus(ExportStatus.PROCESSING);
            return exportJobRepository.save(currentJob);
        });

        if (job == null) {
            log.warn("Export job {} not found for background execution", jobId);
            return;
        }

        try {
            // 2. The requester must still hold the permission now, not only
            // when the job was enqueued
            revalidateRequester(job);
            // 2b. Read rows under the job's scope; build the bytes outside transactions
            final OffsetDateTime generatedAt = OffsetDateTime.now(ZoneOffset.UTC);
            final String timestamp = generatedAt.format(FILE_TS_FORMATTER);
            final ExportTable table = readTable(job, generatedAt);

            final ExportFileWriter writer = fileWriters.writerFor(job.getFormat());
            final byte[] fileBytes = writer.write(table);
            final String courseLabel = job.getCourseId() != null
                    ? datasetFormatter.getCourseFileLabel(job.getCourseId()) : "";
            final String fileName = ExportFileNames.fileName(job.getExportType(), writer.extension(),
                    courseLabel, timestamp);

            // 3. Atomically persist completed status, binary content, and domain outbox event
            tx.executeWithoutResult(status -> {
                tenantContext.apply(ReportScope.forOrganization(job.getOrganizationId()));
                final ExportJob completedJob = exportJobRepository.findById(jobId).orElse(job);
                completedJob.setFileContent(fileBytes);
                completedJob.setFileName(fileName);
                completedJob.setStatus(ExportStatus.COMPLETED);
                completedJob.setCompletedAt(OffsetDateTime.now(ZoneOffset.UTC));
                exportJobRepository.save(completedJob);

                publishExportReadyEvent(completedJob);
            });
        } catch (Throwable ex) {
            log.error("Failed to execute background export job {}", jobId, ex);
            try {
                tx.executeWithoutResult(status -> {
                    tenantContext.apply(ReportScope.forOrganization(job.getOrganizationId()));
                    final ExportJob failedJob = exportJobRepository.findById(jobId).orElse(job);
                    failedJob.setStatus(ExportStatus.FAILED);
                    failedJob.setErrorMessage(failureMessageOf(ex));
                    failedJob.setCompletedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    exportJobRepository.save(failedJob);
                });
            } catch (Throwable persistenceEx) {
                log.error("Failed to persist FAILED status for export job {}", jobId, persistenceEx);
            }
        }
    }

    // A business rule of the report engine (e.g. a report that is too large) tells the
    // user what to change and carries no data, so it is kept; any other failure keeps
    // the generic message and its detail stays in the log.
    private static String failureMessageOf(final Throwable ex) {
        if (ex instanceof OutOfMemoryError) {
            return "Export failed: memory limit exceeded while generating file";
        }
        if (!(ex instanceof BusinessRuleViolationException) || ex.getMessage() == null) {
            return GENERIC_FAILURE;
        }
        final String message = ex.getMessage();
        return message.length() > ERROR_MESSAGE_MAX_LENGTH ? message.substring(0, ERROR_MESSAGE_MAX_LENGTH) : message;
    }

    // The worker has no JWT of the person: it asks the evaluator with the actor
    // and the organization the job persisted, in sensitive mode, so a stale
    // cache grace or a Users outage denies instead of allowing. The organization
    // summary is rechecked with the permission it was requested with: one from
    // the platform has no organization, as the session that asked for it.
    private void revalidateRequester(final ExportJob job) {
        UUID requesterId = parseUuid(job.getRequesterId());
        if (OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE.equals(job.getRequesterRole())) {
            AuthzIdentity platform = new AuthzIdentity(requesterId, null, Set.of(ADMIN_ROLE), false,
                    requesterId != null, null, null, null);
            permissionEvaluator.require(platform, BackofficePermissions.PLATFORM_ORGANIZATION_REPORTS_READ,
                    new String[] {ADMIN_ROLE}, true);
            return;
        }
        AuthzIdentity identity = new AuthzIdentity(requesterId, job.getOrganizationId(),
                job.getRequesterRole() == null ? Set.of() : Set.of(job.getRequesterRole()), false, requesterId != null, null, null, null);
        if (job.getExportType() == ExportType.ORGANIZATION_SUMMARY) {
            permissionEvaluator.require(identity, BackofficePermissions.ORGANIZATION_REPORTS_READ,
                    new String[] {ADMIN_ROLE}, true);
            return;
        }
        permissionEvaluator.require(identity, BackofficePermissions.REPORTS_WRITE,
                new String[] {ADMIN_ROLE, "PROFESSOR"}, true);
    }

    private static UUID parseUuid(final String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }

    // This thread has no request: the scope comes from the job, authorized
    // when it was requested. A read-only transaction gets the RLS role too, so
    // the V20 policies apply even when the application user is a superuser.
    private ExportTable readTable(final ExportJob job, final OffsetDateTime generatedAt) {
        final TransactionTemplate readTx = new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        final ReportScope scope = job.getCourseId() != null
                ? ReportScope.forCourse(job.getCourseId(), job.getOrganizationId())
                : ReportScope.forOrganization(job.getOrganizationId());
        // PAR-18 is in the administration schema, which the RLS role of the read
        // below cannot read: it is asked first, outside of that transaction. This
        // thread has no request, so it is the one of the job's organization.
        final int minimumSample = job.getExportType() == ExportType.DYNAMIC_METRICS
                ? minimumSampleProvider.getMinimumSample(job.getOrganizationId()) : 0;
        // The logo is in the administration schema and the name comes from
        // T01: ask for both outside of that transaction as well.
        final ExportReportMeta.Organization organization =
                reportMetaFactory.findOrganization(job);
        if (job.getExportType() == ExportType.ORGANIZATION_SUMMARY) {
            return readOrganizationSummaryTable(job, generatedAt, organization,
                    readTx, scope);
        }
        return readTx.execute(status -> {
            tenantContext.apply(scope);
            final ExportTable table = job.getExportType() == ExportType.DYNAMIC_METRICS
                    ? datasetFormatter.getDynamicTable(definitionCodec.toDefinition(job.getReportDefinition()),
                            scope, minimumSample)
                    : ExportTable.of(datasetFormatter.getHeaders(job.getExportType(), job.getLanguage()),
                            readRows(job, generatedAt));
            return table.withMeta(reportMetaFactory.build(job, generatedAt, table, organization,
                    filterCodec.toFilter(job.getFilters())));
        });
    }

    private ExportTable readOrganizationSummaryTable(
            final ExportJob job,
            final OffsetDateTime generatedAt,
            final ExportReportMeta.Organization organization,
            final TransactionTemplate readTx,
            final ReportScope scope) {
        final OrganizationSummaryFiltersDto summary =
                OrganizationSummaryColumn.fromColumn(job.getFilters());
        final List<CourseSummaryItemDto> selected =
                OrganizationSummaryRows.select(summary);
        final ExternalContext context = organizationSummaryAssembler
                .loadExternalContext(job.getOrganizationId());
        final ZoneId zone = organizationSummaryAssembler.resolveZone(context);

        Map<String, Integer> enrolled = Map.of();
        boolean rosterAvailable = false;
        try {
            enrolled = readTx.execute(status -> {
                tenantContext.apply(scope);
                return organizationSummaryAssembler.countEnrolledByCourse(
                        job.getOrganizationId(), selected);
            });
            rosterAvailable = true;
        } catch (RuntimeException ex) {
            log.warn("Could not query cohort_roster for organization {}: {}",
                    job.getOrganizationId(), ex.getMessage());
        }

        final List<CourseSummaryItemDto> enrichedCourses =
                organizationSummaryAssembler.mergeEnrollment(
                        selected, enrolled, rosterAvailable);
        final OffsetDateTime effectiveTime = generatedAt != null
                ? generatedAt : OffsetDateTime.now(ZoneOffset.UTC);
        final LocalDate today = effectiveTime.atZoneSameInstant(zone)
                .toLocalDate();
        final ReportTexts texts = ReportTexts.of(job.getLanguage());
        final List<List<String>> rows = OrganizationSummaryRows.toRows(
                enrichedCourses, today, texts);
        final ExportReportMeta baseMeta = reportMetaFactory.build(
                job, generatedAt, enrichedCourses.size(), organization);
        final OrganizationSummaryFiltersDto selectedSummary =
                OrganizationSummaryFiltersDto.builder()
                        .from(summary.getFrom())
                        .to(summary.getTo())
                        .courses(enrichedCourses)
                        .build();
        final ExportReportMeta enrichedMeta = organizationSummaryAssembler
                .enrichMeta(baseMeta, selectedSummary, context, effectiveTime);
        return ExportTable.of(OrganizationSummaryRows.localizedHeaders(texts), rows)
                .withMeta(enrichedMeta);
    }

    /** Forwards persisted ordering only to the administrative audit dataset.
     * @param job persisted export job
     * @param generatedAt file generation instant
     * @return rows in the report's database order
     */
    private List<List<String>> readRows(final ExportJob job, final OffsetDateTime generatedAt) {
        if (job.getExportType() == ExportType.PARAMETERS_AUDIT) {
            return datasetFormatter.getRows(job.getExportType(), job.getCourseId(), generatedAt,
                    filterCodec.toFilter(job.getFilters()), filterCodec.toSort(job.getFilters()),
                    job.getOrganizationId(), job.getLanguage());
        }
        return datasetFormatter.getRows(job.getExportType(), job.getCourseId(), generatedAt,
                filterCodec.toFilter(job.getFilters()), null, job.getOrganizationId(), job.getLanguage());
    }

    private void publishExportReadyEvent(final ExportJob job) {
        final ExportReadyEventPayload payload = ExportReadyEventPayload.builder()
                .studentId(job.getRequesterId())
                .exportId(job.getId())
                .requesterId(job.getRequesterId())
                .organizationId(job.getOrganizationId())
                .courseId(job.getCourseId())
                .exportType(job.getFormat().name())
                .fileUrl(job.getDownloadUrl())
                .expiresAt(job.getExpiresAt())
                .build();

        // Key = recipient (#182): the requester, the same value as student_id.
        final String partitionKey = job.getRequesterId();

        domainEventOutbox.append(OutboxEventRequestDto.builder()
                .aggregateType("ReportExport")
                .aggregateId(job.getId().toString())
                .partitionKey(partitionKey)
                .eventType("EXPORT_READY")
                .payload(payload)
                .topic(notificationProperties.getTopic())
                .organizationId(job.getOrganizationId())
                .build());

        log.info("Published EXPORT_READY outbox event for exportId {}", job.getId());
    }
}
