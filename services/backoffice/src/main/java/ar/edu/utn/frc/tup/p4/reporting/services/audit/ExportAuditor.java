package ar.edu.utn.frc.tup.p4.reporting.services.audit;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCourseIds;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditKeys;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.OrganizationSummaryColumn;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.OrganizationSummaryExportService;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Records accepted exports without file content or exported data rows. */
@Component
@RequiredArgsConstructor
@Slf4j
public class ExportAuditor {

    /** Metric incremented when a platform-level export skips tenant-scoped auditing. */
    static final String SKIPPED_COUNTER = "backoffice_audit_skipped_total";
    /** Low-cardinality reason tag when organization context is absent. */
    static final String REASON_MISSING_ORGANIZATION = "missing_organization";
    /** Fallback tag value when export type metadata is unavailable. */
    private static final String UNKNOWN_EXPORT_TYPE = "UNKNOWN";
    /** Period key. */
    private static final String PERIOD = "period";
    /** Period start key. */
    private static final String PERIOD_FROM = "from";
    /** Period end key. */
    private static final String PERIOD_TO = "to";

    /** Append-only writer joining the acceptance transaction. */
    private final AuditRecorder recorder;
    /** Shared trusted actor policy. */
    private final AuditActorResolver actorResolver;
    /** Trusted request and trace correlation. */
    private final AuditCorrelationResolver correlationResolver;
    /** Applies tenant scope to synchronous export transactions. */
    private final TenantContext tenantContext;
    /** Operational metrics registry for skipped platform audit traces. */
    private final MeterRegistry meterRegistry;

    /** Records a saved job before dispatch in the caller's transaction.
     * @param job persisted metadata, including the target organization
     * @param request accepted request, or null for organization summaries
     */
    public void requested(final ExportJob job, final ExportRequestDto request) {
        String exportType = job.getExportType() == null ? UNKNOWN_EXPORT_TYPE : job.getExportType().name();
        if (job.getOrganizationId() == null) {
            recordSkipped("Skipping export audit without organization context: export_type={}", exportType);
            return;
        }
        Map<String, Object> snapshot = metadata(exportType, job.getFormat(), job.getLanguage());
        snapshot.put("job_id", job.getId().toString());
        if (job.getCourseId() != null) {
            snapshot.put("course_id", job.getCourseId());
        }
        if (job.getExportType() == ExportType.ORGANIZATION_SUMMARY) {
            addSummary(snapshot, job);
        } else if (job.getFilters() != null) {
            snapshot.put("filters", job.getFilters());
        }
        if (request != null && request.getTemplateId() != null) {
            snapshot.put("template_id", request.getTemplateId());
        }
        if (job.getReportDefinition() instanceof Map<?, ?> definition
                && definition.get(PERIOD_FROM) != null && definition.get(PERIOD_TO) != null) {
            snapshot.put(PERIOD, Map.of(PERIOD_FROM, definition.get(PERIOD_FROM), PERIOD_TO, definition.get(PERIOD_TO)));
        }
        record(job.getOrganizationId(), exportType, job.getFormat(), job.getCourseId(), snapshot);
    }

    /** Writes synchronous metadata before the generated file is returned.
     * @param exportType readable export type, including synchronous types
     * @param format generated format
     * @param language applied language
     * @param courseId optional course scope
     * @param filters plain filters, never file content or data rows */
    @Transactional
    public void recordSync(final String exportType, final ExportFormat format, final String language,
                           final String courseId, final Map<String, Object> filters) {
        Optional<UUID> organizationId = OrganizationContext.currentOrganizationId();
        if (organizationId.isEmpty()) {
            recordSkipped("Skipping synchronous export audit without organization context: export_type={}", exportType);
            return;
        }
        tenantContext.apply(ReportScope.forOrganization(organizationId.get()));
        Map<String, Object> snapshot = metadata(exportType, format, language);
        if (filters != null && !filters.isEmpty()) {
            snapshot.put("filters", new LinkedHashMap<>(filters));
        }
        record(organizationId.get(), exportType, format, courseId, snapshot);
    }

    /** Emits a warning and counts tenantless exports skipped from {@code audit_entry}.
     * @param message log template expecting the export type
     * @param exportType export identifier tag
     */
    private void recordSkipped(final String message, final String exportType) {
        String typeTag = exportType == null || exportType.isBlank() ? UNKNOWN_EXPORT_TYPE : exportType;
        log.warn(message, typeTag);
        meterRegistry.counter(SKIPPED_COUNTER,
                "reason", REASON_MISSING_ORGANIZATION,
                "export_type", typeTag).increment();
    }

    /** Reduces organization filters to the period and count, never rows.
     * @param snapshot resulting plain metadata
     * @param job saved organization summary
     */
    private void addSummary(final Map<String, Object> snapshot, final ExportJob job) {
        OrganizationSummaryFiltersDto summary = OrganizationSummaryColumn.fromColumn(job.getFilters());
        snapshot.put(PERIOD, Map.of(PERIOD_FROM, summary.getFrom().toString(), PERIOD_TO, summary.getTo().toString()));
        snapshot.put("courses_count", summary.getCourses().size());
        if (OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE.equals(job.getRequesterRole())) {
            snapshot.put("requested_from", "platform");
        }
    }

    /** Builds common metadata using plain values only.
     * @param exportType readable export type
     * @param format generated format
     * @param language applied language
     * @return mutable plain snapshot
     */
    private Map<String, Object> metadata(final String exportType, final ExportFormat format, final String language) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("export_type", exportType);
        snapshot.put("format", format.name());
        snapshot.put("language", language);
        return snapshot;
    }

    /** Builds trusted routing fields without reading security or headers.
     * @param organizationId target organization
     * @param exportType readable export type
     * @param format generated format
     * @param courseId optional course scope
     * @param snapshot plain export metadata */
    private void record(final UUID organizationId, final String exportType, final ExportFormat format,
                        final String courseId, final Map<String, Object> snapshot) {
        AuditActor actor = actorResolver.current();
        recorder.record(AuditRecord.builder()
                .organizationId(organizationId)
                .eventType(AuditActions.REPORT_EXPORTED)
                .entityType(AuditEntityTypes.REPORT_EXPORT)
                .entityKey(AuditKeys.reportExport(exportType))
                .entityLabel(exportType + " " + format.name())
                .courseId(AuditCourseIds.parseOrNull(courseId))
                .actorId(actor.getActorId())
                .actorRole(actor.getActorRole())
                .actorKind(actor.getActorKind())
                .correlationId(correlationResolver.current())
                .newValue(snapshot)
                .build());
    }
}
