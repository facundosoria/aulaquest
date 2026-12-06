package ar.edu.utn.frc.tup.p4.reporting.services.audit;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies export metadata without file content or course rows. */
@Tag("unit")
@DisplayName("Export audit records")
@ExtendWith(MockitoExtension.class)
class ExportAuditorTest {

    /** Export job identifier, never the readable entity key. */
    private static final UUID JOB_ID = UUID.fromString("abcdef12-0000-0000-0000-000000000001");
    /** Canonical course scope. */
    private static final UUID COURSE_ID = UUID.fromString("12345678-0000-0000-0000-000000000002");
    /** Saved template identifier. */
    private static final long TEMPLATE_ID = 7L;
    /** Append-only writer. */
    @Mock
    private AuditRecorder recorder;
    /** Shared actor policy. */
    @Mock
    private AuditActorResolver actorResolver;
    /** Trusted correlation policy. */
    @Mock
    private AuditCorrelationResolver correlationResolver;
    /** Database tenant scope for synchronous transactions. */
    @Mock
    private TenantContext tenantContext;
    /** Operational metrics registry for skipped platform audits. */
    @Mock
    private MeterRegistry meterRegistry;
    /** Counter returned when tenant context is absent. */
    @Mock
    private Counter skippedCounter;
    /** Component under test. */
    @InjectMocks
    private ExportAuditor auditor;

    /** Clears request state between tests. */
    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Every asynchronous type uses a readable key and trusted identity.
     * @param type supported export type
     */
    @ParameterizedTest
    @EnumSource(value = ExportType.class, names = "ORGANIZATION_SUMMARY", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Accepted jobs record their persisted metadata and caller")
    void requested_acceptedJob_recordsMetadata(ExportType type) {
        // GIVEN
        actor();
        ExportJob job = job(type);
        job.setCourseId(COURSE_ID.toString());
        job.setFilters(Map.of("entity_type", List.of("PARAMETER"), "sort", "occurred_at,desc"));
        ExportRequestDto request = ExportRequestDto.builder().templateId(TEMPLATE_ID).build();
        // WHEN
        auditor.requested(job, request);
        // THEN
        AuditRecord record = recorded();
        assertEquals("REPORT_EXPORTED", record.getEventType());
        assertEquals("REPORT_EXPORT", record.getEntityType());
        assertEquals(type.name(), record.getEntityKey());
        assertEquals(type.name() + " PDF", record.getEntityLabel());
        assertEquals(TestOrganizations.ORGANIZATION_ID, record.getOrganizationId());
        assertEquals(COURSE_ID, record.getCourseId());
        assertEquals("admin-id", record.getActorId());
        assertEquals("ADMIN", record.getActorRole());
        assertEquals(AuditActorKind.PERSON, record.getActorKind());
        assertEquals("request-1", record.getCorrelationId());
        assertNull(record.getActorName());
        assertNull(record.getOldValue());
        assertEquals(Map.of("export_type", type.name(), "format", "PDF", "language", "en",
                "job_id", JOB_ID.toString(), "course_id", COURSE_ID.toString(),
                "filters", job.getFilters(), "template_id", TEMPLATE_ID), record.getNewValue());
    }

    /** The target organization is independent of platform request context. */
    @Test
    @DisplayName("Platform summary records target organization, period and count only")
    void requested_platformSummary_recordsTargetWithoutRows() {
        // GIVEN
        actor();
        ExportJob job = job(ExportType.ORGANIZATION_SUMMARY);
        job.setRequesterRole("PLATFORM_ADMIN");
        job.setFilters(Map.of("from", "2026-10-01", "to", "2026-10-28",
                "courses", List.of(Map.of("id", "course-1", "name", "Do not copy"))));
        // WHEN
        auditor.requested(job, null);
        // THEN
        AuditRecord record = recorded();
        assertEquals(TestOrganizations.ORGANIZATION_ID, record.getOrganizationId());
        assertEquals("ADMIN", record.getActorRole());
        assertNull(record.getCourseId());
        assertEquals(Map.of("export_type", "ORGANIZATION_SUMMARY", "format", "PDF", "language", "en",
                "job_id", JOB_ID.toString(), "period", Map.of("from", "2026-10-01", "to", "2026-10-28"),
                "courses_count", 1, "requested_from", "platform"), record.getNewValue());
    }

    /** Optional fields are not invented when absent. */
    @Test
    @DisplayName("Unscoped exports omit absent filters and template")
    void requested_optionalMetadataAbsent_recordsMinimalSnapshot() {
        // GIVEN
        actor();
        // WHEN
        auditor.requested(job(ExportType.PARAMETERS_AUDIT), null);
        // THEN
        AuditRecord record = recorded();
        assertNull(record.getCourseId());
        assertEquals(Map.of("export_type", "PARAMETERS_AUDIT", "format", "PDF",
                "language", "en", "job_id", JOB_ID.toString()), record.getNewValue());
    }

    /** Resolved dates, not a mutable request definition, describe the export. */
    @Test
    @DisplayName("Dynamic export records the resolved period stored in its job")
    void requested_dynamicDefinition_recordsPersistedPeriod() {
        // GIVEN
        actor();
        ExportJob job = job(ExportType.DYNAMIC_METRICS);
        job.setReportDefinition(Map.of("from", "2026-10-01", "to", "2026-10-28"));
        // WHEN
        auditor.requested(job, ExportRequestDto.builder().build());
        // THEN
        Map<?, ?> snapshot = (Map<?, ?>) recorded().getNewValue();
        assertEquals(Map.of("from", "2026-10-01", "to", "2026-10-28"), snapshot.get("period"));
    }

    /** A definition without dates must not break acceptance. */
    @Test
    @DisplayName("Definition without dates records no period")
    void requested_definitionWithoutDates_recordsNoPeriod() {
        // GIVEN
        actor();
        ExportJob job = job(ExportType.DYNAMIC_METRICS);
        job.setReportDefinition(Map.of("metric", "x"));
        // WHEN
        auditor.requested(job, ExportRequestDto.builder().build());
        // THEN
        Map<?, ?> snapshot = (Map<?, ?>) recorded().getNewValue();
        assertEquals(false, snapshot.containsKey("period"));
    }

    /** Organization sessions do not acquire the platform route marker. */
    @Test
    @DisplayName("Organization summary omits platform marker and course rows")
    void requested_organizationSummary_recordsOnlyPeriodAndCount() {
        // GIVEN
        actor();
        ExportJob job = job(ExportType.ORGANIZATION_SUMMARY);
        job.setRequesterRole("GESTOR");
        job.setFilters(Map.of("from", "2026-10-01", "to", "2026-10-28", "courses", List.of()));
        // WHEN
        auditor.requested(job, null);
        // THEN
        assertEquals(Map.of("export_type", "ORGANIZATION_SUMMARY", "format", "PDF", "language", "en",
                "job_id", JOB_ID.toString(), "period", Map.of("from", "2026-10-01", "to", "2026-10-28"),
                "courses_count", 0), recorded().getNewValue());
    }

    /** Legacy jobs without a tenant emit a warning and increment the skip metric. */
    @Test
    @DisplayName("Job without organization skips the audit writer, warns and increments counter")
    void requested_missingOrganization_skipsWrite() {
        // GIVEN
        ExportJob job = job(ExportType.PARAMETERS_AUDIT);
        job.setOrganizationId(null);
        when(meterRegistry.counter(ExportAuditor.SKIPPED_COUNTER,
                "reason", ExportAuditor.REASON_MISSING_ORGANIZATION,
                "export_type", "PARAMETERS_AUDIT")).thenReturn(skippedCounter);
        Logger logger = (Logger) LoggerFactory.getLogger(ExportAuditor.class);
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.WARN);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // WHEN
            auditor.requested(job, null);
            // THEN
            verifyNoInteractions(recorder, actorResolver, correlationResolver, tenantContext);
            verify(skippedCounter).increment();
            assertTrue(logs.list.stream().anyMatch(event -> event.getLevel() == Level.WARN
                    && event.getFormattedMessage().contains("PARAMETERS_AUDIT")));
        } finally {
            logger.detachAppender(logs);
            logs.stop();
            logger.setLevel(previousLevel);
        }
    }

    /** Audit failures must reach the acceptance transaction. */
    @Test
    @DisplayName("Recorder failure propagates to prevent acceptance")
    void requested_recorderFailure_propagates() {
        // GIVEN
        actor();
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(recorder).record(any(AuditRecord.class));
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> auditor.requested(job(ExportType.PARAMETERS_AUDIT), null));
        // THEN
        assertEquals(failure, thrown);
    }

    /** Platform synchronous downloads have no tenant to audit, so warn and meter them. */
    @Test
    @DisplayName("Synchronous platform export without organization warns, counters and skips audit")
    void recordSync_missingOrganization_skipsWrite() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        when(meterRegistry.counter(ExportAuditor.SKIPPED_COUNTER,
                "reason", ExportAuditor.REASON_MISSING_ORGANIZATION,
                "export_type", "CSAT")).thenReturn(skippedCounter);
        Logger logger = (Logger) LoggerFactory.getLogger(ExportAuditor.class);
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.WARN);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // WHEN
            auditor.recordSync("CSAT", ExportFormat.CSV, "en", null, Map.of());
            // THEN
            verifyNoInteractions(recorder, tenantContext, actorResolver, correlationResolver);
            verify(skippedCounter).increment();
            assertTrue(logs.list.stream().anyMatch(event -> event.getLevel() == Level.WARN
                    && event.getFormattedMessage().contains("CSAT")));
        } finally {
            logger.detachAppender(logs);
            logs.stop();
            logger.setLevel(previousLevel);
        }
    }

    /** Synchronous writes apply tenant scope in their own transaction. */
    @Test
    @DisplayName("Synchronous export records before a file can be returned")
    void recordSync_organizationPresent_appliesTenantAndRecords() {
        // GIVEN
        actor();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        // WHEN
        auditor.recordSync("CSAT", ExportFormat.CSV, "en", COURSE_ID.toString(), Map.of("period", "month"));
        // THEN
        verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        AuditRecord record = recorded();
        assertEquals("CSAT", record.getEntityKey());
        assertEquals(COURSE_ID, record.getCourseId());
        assertEquals(Map.of("export_type", "CSAT", "format", "CSV", "language", "en",
                "filters", Map.of("period", "month")), record.getNewValue());
    }

    /** Empty and absent synchronous filters produce no invented metadata.
     * @param absent whether the filters are absent rather than empty
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Synchronous exports omit absent or empty filters")
    void recordSync_noFilters_recordsMinimalSnapshot(boolean absent) {
        // GIVEN
        actor();
        organization();
        // WHEN
        auditor.recordSync("PARAMETERS", ExportFormat.CSV, "en", "CS-101", absent ? null : Map.of());
        // THEN
        AuditRecord record = recorded();
        assertNull(record.getCourseId());
        assertEquals(Map.of("export_type", "PARAMETERS", "format", "CSV", "language", "en"), record.getNewValue());
    }

    /** Synchronous failures must prevent the caller from returning a file. */
    @Test
    @DisplayName("Synchronous audit failure propagates before file return")
    void recordSync_recorderFailure_propagates() {
        // GIVEN
        actor();
        organization();
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(recorder).record(any(AuditRecord.class));
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> auditor.recordSync("PARAMETERS", ExportFormat.CSV, "en", null, Map.of()));
        // THEN
        assertEquals(failure, thrown);
    }

    /** Installs trusted organization context for synchronous exports. */
    private void organization() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /** Supplies trusted request metadata without reading security state. */
    private void actor() {
        when(actorResolver.current()).thenReturn(AuditActor.builder().actorId("admin-id")
                .actorRole("ADMIN").actorKind(AuditActorKind.PERSON).build());
        when(correlationResolver.current()).thenReturn("request-1");
    }

    /** Builds a persisted job without file or report data.
     * @param type export type
     * @return job metadata
     */
    private ExportJob job(ExportType type) {
        ExportJob job = new ExportJob();
        job.setId(JOB_ID);
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setExportType(type);
        job.setFormat(ExportFormat.PDF);
        job.setLanguage("en");
        return job;
    }

    /** Captures exactly one append-only write.
     * @return recorded action
     */
    private AuditRecord recorded() {
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(recorder).record(captor.capture());
        return captor.getValue();
    }
}
