package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.UsersUnavailableException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.configs.ExportNotificationProperties;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReadyEventPayload;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ExportJobRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.CsvStreamGenerator;
import ar.edu.utn.frc.tup.p4.reporting.services.ExcelStreamGenerator;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.PdfStreamGenerator;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class AsyncReportExportProcessorImplTest {

    private static final String COURSE_ID = "CS-101";
    private static final String TOPIC = "notifications.test";
    private static final int MINIMUM_SAMPLE = 7;

    @Mock
    private ExportJobRepository exportJobRepository;

    @Mock
    private CsvStreamGenerator csvStreamGenerator;

    @Mock
    private PdfStreamGenerator pdfStreamGenerator;

    @Mock
    private ExcelStreamGenerator excelStreamGenerator;

    @Mock
    private ReportDatasetFormatter datasetFormatter;

    @Mock
    private DomainEventOutbox domainEventOutbox;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private PermissionEvaluator permissionEvaluator;

    @Mock
    private DynamicExportDefinitionCodec definitionCodec;

    @Mock
    private MinimumSampleProvider minimumSampleProvider;

    @Mock
    private ExportReportMetaFactory reportMetaFactory;

    @Mock
    private OrganizationSummaryReportAssembler organizationSummaryAssembler;

    private AsyncReportExportProcessorImpl asyncProcessor;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactionManager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
            }
        };

        asyncProcessor = new AsyncReportExportProcessorImpl(
                exportJobRepository,
                new ExportFileWriters(List.of(
                        new CsvFileWriter(csvStreamGenerator),
                        new PdfFileWriter(pdfStreamGenerator),
                        new ExcelFileWriter(excelStreamGenerator))),
                datasetFormatter,
                domainEventOutbox,
                transactionManager,
                tenantContext,
                notificationProperties(),
                new AuditExportFilterCodec(new ObjectMapper().registerModule(new JavaTimeModule())),
                permissionEvaluator,
                definitionCodec,
                minimumSampleProvider,
                reportMetaFactory,
                organizationSummaryAssembler
        );
        // The worker has no request: PAR-18 is the one of the organization of the job.
        lenient().when(minimumSampleProvider.getMinimumSample(TestOrganizations.ORGANIZATION_ID))
                .thenReturn(MINIMUM_SAMPLE);
    }

    private static ExportNotificationProperties notificationProperties() {
        ExportNotificationProperties properties = new ExportNotificationProperties();
        properties.setTopic(TOPIC);
        return properties;
    }

    @Test
    @DisplayName("processExportAsync when job exists generates CSV, marks COMPLETED and emits EXPORT_READY")
    void processExportAsync_validJob_completesSuccessfully() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setRequesterId("user-1");
        job.setRequesterRole("PROFESSOR");
        job.setCourseId(COURSE_ID);
        job.setExportType(ExportType.COHORT_SUMMARY);
        job.setFormat(ExportFormat.CSV);
        job.setStatus(ExportStatus.PENDING);
        job.setDownloadUrl("/api/backoffice/reports/exports/" + jobId + "/download");
        job.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(24));

        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        // A real JPA save returns the entity; null would read as "job not found"
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(datasetFormatter.getHeaders(eq(ExportType.COHORT_SUMMARY), any())).thenReturn(List.of("h1", "h2"));
        when(datasetFormatter.getRows(eq(ExportType.COHORT_SUMMARY), eq(COURSE_ID), any(OffsetDateTime.class),
                any(AuditHistoryFilter.class), isNull(), any(), any()))
                .thenReturn(List.of(List.of("v1", "v2")));

        byte[] fakeCsv = "h1,h2\r\nv1,v2\r\n".getBytes(StandardCharsets.UTF_8);
        when(csvStreamGenerator.generateCsvBytes(anyList(), anyList())).thenReturn(fakeCsv);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        assertNotNull(job.getFileContent());
        assertNotNull(job.getCompletedAt());

        ArgumentCaptor<OutboxEventRequestDto> outboxCaptor = ArgumentCaptor.forClass(OutboxEventRequestDto.class);
        verify(domainEventOutbox).append(outboxCaptor.capture());
        OutboxEventRequestDto event = outboxCaptor.getValue();
        assertEquals("EXPORT_READY", event.getEventType());
        assertEquals("user-1", event.getPartitionKey());
        assertEquals(TOPIC, event.getTopic());
        assertTrue(event.getPayload() instanceof ExportReadyEventPayload);
        ExportReadyEventPayload payload = (ExportReadyEventPayload) event.getPayload();
        assertEquals("user-1", payload.getStudentId());
        // #182: the Kafka key is the recipient the payload names
        assertEquals(payload.getStudentId(), event.getPartitionKey());
        assertEquals("CSV", payload.getExportType());
        assertEquals("/api/backoffice/reports/exports/" + jobId + "/download", payload.getFileUrl());
    }

    @Test
    @DisplayName("processExportAsync when error occurs marks job as FAILED and skips outbox")
    void processExportAsync_generatorFails_marksFailed() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setStatus(ExportStatus.PENDING);
        job.setExportType(ExportType.PARAMETERS_AUDIT);

        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        // A real JPA save returns the entity; null would read as "job not found"
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(datasetFormatter.getHeaders(any(), any())).thenReturn(List.of("metric"));
        when(datasetFormatter.getRows(any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of(List.of("row")));
        when(csvStreamGenerator.generateCsvBytes(anyList(), anyList())).thenThrow(new RuntimeException("CSV error"));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals("Export failed", job.getErrorMessage());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("processExportAsync stores at most 500 chars of a long failure message, so FAILED can be saved")
    void processExportAsync_longFailureMessage_isNeverStored() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setStatus(ExportStatus.PENDING);
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.CSV);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(csvStreamGenerator.generateCsvBytes(any(), any()))
                .thenThrow(new RuntimeException("x".repeat(2000)));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals("Export failed", job.getErrorMessage());
    }

    @Test
    @DisplayName("processExportAsync stores a generic message when the failure has none")
    void processExportAsync_failureWithoutMessage_usesGenericMessage() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.CSV);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(csvStreamGenerator.generateCsvBytes(any(), any())).thenThrow(new RuntimeException());

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals("Export failed", job.getErrorMessage());
    }

    @Test
    @DisplayName("processExportAsync ends FAILED when the PDF generator throws")
    void processExportAsync_pdfGeneratorFails_marksFailed() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.PDF);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(pdfStreamGenerator.generatePdfBytes(any(), any(), any())).thenThrow(new IllegalStateException("pdf boom"));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals("Export failed", job.getErrorMessage());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("processExportAsync ends FAILED when the XLSX generator throws")
    void processExportAsync_xlsxGeneratorFails_marksFailed() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.XLSX);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(excelStreamGenerator.generateExcelBytes(any(), any())).thenThrow(new IllegalStateException("xlsx boom"));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals("Export failed", job.getErrorMessage());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("processExportAsync when job not found exits gracefully")
    void processExportAsync_jobNotFound_noAction() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.empty());

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        verify(csvStreamGenerator, never()).generateCsvBytes(anyList(), anyList());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("processExportAsync when the failure itself cannot be persisted logs and does not propagate")
    void processExportAsync_persistingFailureFails_swallowsTheError() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setStatus(ExportStatus.PENDING);
        job.setExportType(ExportType.PARAMETERS_AUDIT);

        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class)))
                .thenAnswer(invocation -> invocation.getArgument(0))
                .thenThrow(new RuntimeException("Failed to persist FAILED status"));
        when(csvStreamGenerator.generateCsvBytes(anyList(), anyList()))
                .thenThrow(new RuntimeException("CSV error"));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("processExportAsync reads a course export under that course's scope, in a read-only transaction")
    void processExportAsync_courseJob_readsRowsUnderTheCourseScope() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setCourseId(COURSE_ID);
        job.setExportType(ExportType.COHORT_SUMMARY);
        job.setFormat(ExportFormat.CSV);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        doAnswer(invocation -> {
            assertTrue(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return null;
        }).when(tenantContext).apply(ReportScope.forCourse(COURSE_ID, TestOrganizations.ORGANIZATION_ID));
        when(csvStreamGenerator.generateCsvBytes(any(), any())).thenReturn(new byte[0]);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        verify(tenantContext).apply(ReportScope.forCourse(COURSE_ID, TestOrganizations.ORGANIZATION_ID));
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
    }

    @Test
    @DisplayName("processExportAsync reads a platform export without course under the ALL scope")
    void processExportAsync_jobWithoutCourse_readsRowsUnderAllScope() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.CSV);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(csvStreamGenerator.generateCsvBytes(any(), any())).thenReturn(new byte[0]);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN: once to read the rows and once to write the result back
        verify(tenantContext, times(2)).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
    }

    @Test
    @DisplayName("processExportAsync for a course job names the file after the course, not its identifier")
    void processExportAsync_courseJob_buildsFileNameWithCourseName() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setCourseId(COURSE_ID);
        job.setExportType(ExportType.COHORT_SUMMARY);
        job.setFormat(ExportFormat.CSV);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(csvStreamGenerator.generateCsvBytes(any(), any())).thenReturn(new byte[0]);
        when(datasetFormatter.getCourseFileLabel(COURSE_ID)).thenReturn("programacion-iv");

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertNotNull(job.getFileName());
        assertTrue(job.getFileName().startsWith("export_cohort_summary_programacion-iv_"));
        assertTrue(job.getFileName().endsWith(".csv"));
        assertFalse(job.getFileName().contains(COURSE_ID));
    }

    @Test
    @DisplayName("processExportAsync for a course whose name is unknown leaves the course out of the file name")
    void processExportAsync_courseJobWithoutKnownName_buildsFileNameWithoutCourse() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setCourseId(COURSE_ID);
        job.setExportType(ExportType.COHORT_SUMMARY);
        job.setFormat(ExportFormat.CSV);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(csvStreamGenerator.generateCsvBytes(any(), any())).thenReturn(new byte[0]);
        when(datasetFormatter.getCourseFileLabel(COURSE_ID)).thenReturn("");

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertTrue(job.getFileName().matches("export_cohort_summary_\\d{8}_\\d{6}\\.csv"), job.getFileName());
    }

    @Test
    @DisplayName("processExportAsync for a platform job uses the requester as partition key")
    void processExportAsync_jobWithoutCourse_usesRequesterAsPartitionKey() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setRequesterId("user-1");
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.CSV);
        job.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(24));
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(csvStreamGenerator.generateCsvBytes(any(), any())).thenReturn(new byte[0]);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        ArgumentCaptor<OutboxEventRequestDto> outboxCaptor = ArgumentCaptor.forClass(OutboxEventRequestDto.class);
        verify(domainEventOutbox).append(outboxCaptor.capture());
        assertEquals("user-1", outboxCaptor.getValue().getPartitionKey());
        assertEquals("EXPORT_READY", outboxCaptor.getValue().getEventType());
    }

    @Test
    @DisplayName("processExportAsync for PDF format invokes pdfStreamGenerator and saves .pdf file")
    void processExportAsync_pdfFormat_invokesPdfGenerator() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setRequesterId("admin-1");
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.PDF);
        job.setStatus(ExportStatus.PENDING);
        job.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(24));

        byte[] fakePdf = "%PDF-1.4 test".getBytes(StandardCharsets.UTF_8);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(datasetFormatter.getHeaders(eq(ExportType.PARAMETERS_AUDIT), any())).thenReturn(List.of("Col1"));
        job.setFilters(Map.of("sort", "entity_name,asc", "resource", "PAR-12"));
        when(datasetFormatter.getRows(eq(ExportType.PARAMETERS_AUDIT), eq(null), any(OffsetDateTime.class),
                eq(AuditHistoryFilter.of("PAR-12", null, null, null, null)), eq("entity_name,asc"), any(), any()))
                .thenReturn(List.of(List.of("Val1")));
        when(pdfStreamGenerator.generatePdfBytes(isNull(), anyList(), anyList())).thenReturn(fakePdf);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        assertArrayEquals(fakePdf, job.getFileContent());
        assertTrue(job.getFileName().endsWith(".pdf"));
        verify(pdfStreamGenerator).generatePdfBytes(isNull(), anyList(), anyList());
        verify(csvStreamGenerator, never()).generateCsvBytes(anyList(), anyList());
    }

    @Test
    @DisplayName("processExportAsync reads the organization before the read opens and hands the report information to the PDF writer")
    void processExportAsync_pdfFormat_passesTheReportInformationToTheGenerator() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setRequesterId("admin-1");
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.PDF);
        job.setStatus(ExportStatus.PENDING);
        job.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(24));
        ExportReportMeta.Organization organization =
                new ExportReportMeta.Organization("TUP", "data:image/png;base64,AAAA");
        ExportReportMeta meta = new ExportReportMeta("Auditoría de parámetros globales", "Historial de cambios",
                organization, "04/11/2026 03:50",
                List.of(new ExportReportMeta.Item("Registros", "1")));
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(datasetFormatter.getHeaders(eq(ExportType.PARAMETERS_AUDIT), any())).thenReturn(List.of("Col1"));
        when(datasetFormatter.getRows(eq(ExportType.PARAMETERS_AUDIT), eq(null), any(OffsetDateTime.class),
                eq(AuditHistoryFilter.NONE), isNull(), any(), any())).thenReturn(List.of(List.of("Val1")));
        when(reportMetaFactory.findOrganization(job)).thenReturn(organization);
        when(reportMetaFactory.build(eq(job), any(OffsetDateTime.class), any(ExportTable.class), eq(organization),
                any())).thenReturn(meta);
        when(pdfStreamGenerator.generatePdfBytes(eq(meta), anyList(), anyList()))
                .thenReturn("%PDF-1.4 test".getBytes(StandardCharsets.UTF_8));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN: the file is the PDF the generator made with that information
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        verify(pdfStreamGenerator).generatePdfBytes(eq(meta), eq(List.of("Col1")), eq(List.of(List.of("Val1"))));
    }

    @Test
    @DisplayName("processExportAsync for XLSX format invokes excelStreamGenerator and saves .xlsx file")
    void processExportAsync_xlsxFormat_invokesExcelGenerator() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setRequesterId("admin-1");
        job.setExportType(ExportType.STUDENTS_AT_RISK);
        job.setFormat(ExportFormat.XLSX);
        job.setStatus(ExportStatus.PENDING);
        job.setCourseId(COURSE_ID);
        job.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(24));

        byte[] fakeXlsx = "PK...fake-excel".getBytes(StandardCharsets.UTF_8);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(datasetFormatter.getHeaders(eq(ExportType.STUDENTS_AT_RISK), any())).thenReturn(List.of("Col1"));
        when(datasetFormatter.getRows(eq(ExportType.STUDENTS_AT_RISK), eq(COURSE_ID), any(OffsetDateTime.class),
                any(AuditHistoryFilter.class), isNull(), any(), any()))
                .thenReturn(List.of(List.of("Val1")));
        when(excelStreamGenerator.generateExcelBytes(anyList(), anyList())).thenReturn(fakeXlsx);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        assertArrayEquals(fakeXlsx, job.getFileContent());
        assertTrue(job.getFileName().endsWith(".xlsx"));
        verify(excelStreamGenerator).generateExcelBytes(anyList(), anyList());
        verify(csvStreamGenerator, never()).generateCsvBytes(anyList(), anyList());
    }

    private ExportJob pendingJobOfRequester(UUID jobId) {
        ExportJob job = new ExportJob();
        job.setId(jobId);
        job.setRequesterId("7c1f3a52-2b8e-4c0f-9a51-6d0c0b2f1a10");
        job.setRequesterRole("PROFESSOR");
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setCourseId(COURSE_ID);
        job.setExportType(ExportType.COHORT_SUMMARY);
        job.setFormat(ExportFormat.CSV);
        job.setStatus(ExportStatus.PENDING);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        return job;
    }

    @Test
    @DisplayName("processExportAsync revalidates the persisted requester, in sensitive mode, before reading rows")
    void processExportAsync_revokedRequester_failsWithoutFileNorEvent() {
        // GIVEN: the permission was revoked between the enqueue and the execution
        UUID jobId = UUID.randomUUID();
        ExportJob job = pendingJobOfRequester(jobId);
        doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(AuthzIdentity.class), eq("backoffice.reports.write"), any(String[].class), eq(true));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        ArgumentCaptor<AuthzIdentity> identity = ArgumentCaptor.forClass(AuthzIdentity.class);
        verify(permissionEvaluator).require(identity.capture(), eq("backoffice.reports.write"),
                any(String[].class), eq(true));
        assertEquals(UUID.fromString(job.getRequesterId()), identity.getValue().userId());
        assertEquals(TestOrganizations.ORGANIZATION_ID, identity.getValue().organizationId());
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals(null, job.getFileContent());
        verifyNoInteractions(datasetFormatter, domainEventOutbox);
    }

    @Test
    @DisplayName("processExportAsync rechecks an organization summary with the org-reports permission it was requested with")
    void processExportAsync_organizationSummary_revalidatesOrganizationReports() {
        // GIVEN: a GESTOR with the org-reports grant, who has no reports.write legacy role
        UUID jobId = UUID.randomUUID();
        ExportJob job = pendingJobOfRequester(jobId);
        job.setRequesterRole("GESTOR");
        job.setCourseId(null);
        job.setExportType(ExportType.ORGANIZATION_SUMMARY);
        job.setFormat(ExportFormat.PDF);
        doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(AuthzIdentity.class), any(String.class), any(String[].class), eq(true));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        verify(permissionEvaluator).require(any(AuthzIdentity.class),
                eq(BackofficePermissions.ORGANIZATION_REPORTS_READ), eq(new String[] {"ADMIN"}), eq(true));
        verify(permissionEvaluator, never()).require(any(AuthzIdentity.class),
                eq(BackofficePermissions.REPORTS_WRITE), any(String[].class), eq(true));
        assertEquals(ExportStatus.FAILED, job.getStatus());
    }

    @Test
    @DisplayName("processExportAsync rechecks a platform summary with the platform permission and no organization")
    void processExportAsync_platformSummary_revalidatesPlatformPermissionWithoutOrganization() {
        // GIVEN: the platform administrator lost the platform permission after asking
        UUID jobId = UUID.randomUUID();
        ExportJob job = pendingJobOfRequester(jobId);
        job.setRequesterRole(OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE);
        job.setCourseId(null);
        job.setExportType(ExportType.ORGANIZATION_SUMMARY);
        job.setFormat(ExportFormat.PDF);
        doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(AuthzIdentity.class), any(String.class), any(String[].class), eq(true));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        ArgumentCaptor<AuthzIdentity> identity = ArgumentCaptor.forClass(AuthzIdentity.class);
        verify(permissionEvaluator).require(identity.capture(),
                eq(BackofficePermissions.PLATFORM_ORGANIZATION_REPORTS_READ), eq(new String[] {"ADMIN"}), eq(true));
        assertEquals(UUID.fromString(job.getRequesterId()), identity.getValue().userId());
        assertEquals(null, identity.getValue().organizationId());
        verify(permissionEvaluator, never()).require(any(AuthzIdentity.class),
                eq(BackofficePermissions.ORGANIZATION_REPORTS_READ), any(String[].class), eq(true));
        assertEquals(ExportStatus.FAILED, job.getStatus());
    }

    @Test
    @DisplayName("processExportAsync fails closed when Users cannot confirm the permission of the requester")
    void processExportAsync_usersUnavailable_failsWithoutFileNorEvent() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = pendingJobOfRequester(jobId);
        doThrow(new UsersUnavailableException()).when(permissionEvaluator)
                .require(any(AuthzIdentity.class), any(String.class), any(String[].class), eq(true));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        verifyNoInteractions(datasetFormatter, domainEventOutbox);
    }

    @Test
    @DisplayName("processExportAsync stores the result under the scope of the job's organization")
    void processExportAsync_validJob_storesTheResultUnderTheOrganizationScope() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        pendingJobOfRequester(jobId);
        when(datasetFormatter.getHeaders(eq(ExportType.COHORT_SUMMARY), any())).thenReturn(List.of("h"));
        when(datasetFormatter.getRows(any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of(List.of("v")));
        when(csvStreamGenerator.generateCsvBytes(anyList(), anyList())).thenReturn(new byte[] {1});

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN: system scope only locates the job; the write-back is bound to its organization
        verify(tenantContext).applySystemScope();
        verify(tenantContext, atLeastOnce())
                .apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
    }

    private static ReportConfigDto dynamicDefinition() {
        return ReportConfigDto.builder().courseId(COURSE_ID).metrics(List.of(ReportMetric.APPROVAL_RATE))
                .from(LocalDate.of(2026, 10, 1)).to(LocalDate.of(2026, 10, 28)).build();
    }

    private static ReportScope dynamicScope() {
        return ReportScope.forCourse(COURSE_ID, TestOrganizations.ORGANIZATION_ID);
    }

    private ExportJob dynamicJob(final UUID jobId, final ExportFormat format) {
        ExportJob job = new ExportJob();
        job.setId(jobId);
        job.setRequesterId("7c1f3a52-2b8e-4c0f-9a51-6d0c0b2f1a10");
        job.setRequesterRole("PROFESSOR");
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setCourseId(COURSE_ID);
        job.setExportType(ExportType.DYNAMIC_METRICS);
        job.setFormat(format);
        job.setStatus(ExportStatus.PENDING);
        job.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(24));
        job.setReportDefinition(Map.of("course_id", COURSE_ID));
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        return job;
    }

    @Test
    @DisplayName("processExportAsync for a dynamic export writes the table of its definition under the course scope")
    void processExportAsync_dynamicJob_writesTheTableOfItsDefinition() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = dynamicJob(jobId, ExportFormat.CSV);
        ReportConfigDto definition = dynamicDefinition();
        when(definitionCodec.toDefinition(job.getReportDefinition())).thenReturn(definition);
        when(datasetFormatter.getDynamicTable(definition, dynamicScope(), MINIMUM_SAMPLE))
                .thenReturn(ExportTable.of(List.of("Tasa de aprobación (%)", "Período"),
                        List.of(List.of("42.50", "01/10/2026 - 28/10/2026"))));
        when(datasetFormatter.getCourseFileLabel(COURSE_ID)).thenReturn("programacion-iv");
        when(csvStreamGenerator.generateCsvBytes(List.of("Tasa de aprobación (%)", "Período"),
                List.of(List.of("42.50", "01/10/2026 - 28/10/2026")))).thenReturn(new byte[] {1});

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        verify(tenantContext).apply(dynamicScope());
        verify(datasetFormatter, never()).getRows(any(), any(), any(), any(), any(), any(), any());
        assertTrue(job.getFileName().startsWith("export_dynamic_metrics_programacion-iv_"), job.getFileName());
    }

    @Test
    @DisplayName("processExportAsync for a dynamic export reads the PAR-18 of the organization of the job")
    void processExportAsync_dynamicJob_readsTheMinimumOfTheOrganizationOfTheJob() {
        // GIVEN a job of an organization whose PAR-18 is higher than the one of the others
        UUID jobId = UUID.randomUUID();
        UUID otherOrganization = UUID.fromString("22222222-2222-4222-8222-222222222222");
        ExportJob job = dynamicJob(jobId, ExportFormat.CSV);
        job.setOrganizationId(otherOrganization);
        ReportScope scope = ReportScope.forCourse(COURSE_ID, otherOrganization);
        ReportConfigDto definition = dynamicDefinition();
        when(minimumSampleProvider.getMinimumSample(otherOrganization)).thenReturn(12);
        when(definitionCodec.toDefinition(job.getReportDefinition())).thenReturn(definition);
        when(datasetFormatter.getDynamicTable(definition, scope, 12))
                .thenReturn(ExportTable.of(List.of("Período"), List.of()));
        when(datasetFormatter.getCourseFileLabel(COURSE_ID)).thenReturn("programacion-iv");
        when(csvStreamGenerator.generateCsvBytes(List.of("Período"), List.of())).thenReturn(new byte[] {1});

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN: the worker has no request, so the value is asked for with the organization of the job
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        verify(minimumSampleProvider).getMinimumSample(otherOrganization);
        verify(minimumSampleProvider, never()).getMinimumSample();
        verify(datasetFormatter).getDynamicTable(definition, scope, 12);
    }

    @Test
    @DisplayName("processExportAsync for a dynamic Excel export keeps the numeric columns of its table")
    void processExportAsync_dynamicJobXlsx_passesTheNumericColumns() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = dynamicJob(jobId, ExportFormat.XLSX);
        ReportConfigDto definition = dynamicDefinition();
        ExportTable table = new ExportTable(List.of("Alumnos activos", "Período"),
                List.of(List.of("3", "01/10/2026 - 28/10/2026")), Set.of(0));
        byte[] fakeXlsx = "PK...fake-excel".getBytes(StandardCharsets.UTF_8);
        when(definitionCodec.toDefinition(job.getReportDefinition())).thenReturn(definition);
        when(datasetFormatter.getDynamicTable(definition, dynamicScope(), MINIMUM_SAMPLE)).thenReturn(table);
        when(excelStreamGenerator.generateExcelBytes(table.headers(), table.rows(), Set.of(0))).thenReturn(fakeXlsx);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        assertArrayEquals(fakeXlsx, job.getFileContent());
        assertTrue(job.getFileName().endsWith(".xlsx"));
    }

    @Test
    @DisplayName("processExportAsync ends FAILED, without building a table, when a dynamic export has no definition")
    void processExportAsync_dynamicJobWithoutDefinition_marksFailed() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = dynamicJob(jobId, ExportFormat.CSV);
        job.setReportDefinition(null);
        when(definitionCodec.toDefinition(null))
                .thenThrow(new IllegalStateException("The export job has no report definition"));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals("Export failed", job.getErrorMessage());
        verify(datasetFormatter, never()).getDynamicTable(any(), any(), anyInt());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("processExportAsync tells the user what to change when the report is too large")
    void processExportAsync_reportTooLarge_storesTheBusinessMessage() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = dynamicJob(jobId, ExportFormat.CSV);
        ReportConfigDto definition = dynamicDefinition();
        String message = "The report covers more than 20000 attempts; narrow its period or its course";
        when(definitionCodec.toDefinition(job.getReportDefinition())).thenReturn(definition);
        when(datasetFormatter.getDynamicTable(definition, dynamicScope(), MINIMUM_SAMPLE))
                .thenThrow(new BusinessRuleViolationException(BackofficeErrorCode.BACKOFFICE_REPORT_TOO_LARGE,
                        Map.of("limit", 20000, "matched", 20001), message));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals(message, job.getErrorMessage());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("processExportAsync cuts a long business message to the size of the error column")
    void processExportAsync_longBusinessMessage_isCutTo500() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = dynamicJob(jobId, ExportFormat.CSV);
        ReportConfigDto definition = dynamicDefinition();
        when(definitionCodec.toDefinition(job.getReportDefinition())).thenReturn(definition);
        when(datasetFormatter.getDynamicTable(definition, dynamicScope(), MINIMUM_SAMPLE))
                .thenThrow(new BusinessRuleViolationException("x".repeat(2000)));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals(500, job.getErrorMessage().length());
    }
    @Test
    @DisplayName("processExportAsync when OutOfMemoryError occurs marks job as FAILED with memory limit message")
    void processExportAsync_whenOutOfMemoryError_marksJobAsFailed() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJob job = new ExportJob();
        job.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        job.setId(jobId);
        job.setExportType(ExportType.PARAMETERS_AUDIT);
        job.setFormat(ExportFormat.PDF);
        when(exportJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(pdfStreamGenerator.generatePdfBytes(any(), any(), any())).thenThrow(new OutOfMemoryError("Java heap space"));

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.FAILED, job.getStatus());
        assertEquals("Export failed: memory limit exceeded while generating file", job.getErrorMessage());
        verify(domainEventOutbox, never()).append(any());
    }

    @Test
    @DisplayName("processExportAsync for ORGANIZATION_SUMMARY enriches Day-0 courses with roster and meta")
    void processExportAsync_organizationSummary_readsRosterAndEnrichesMeta() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        LocalDate from = LocalDate.now(ZoneOffset.UTC).minusDays(10);
        LocalDate to = LocalDate.now(ZoneOffset.UTC);
        CourseSummaryItemDto course = CourseSummaryItemDto.builder()
                .id("c-1")
                .name("P4-A")
                .subjectName("Programación IV")
                .cohortLabel("2W2")
                .status("ACTIVE")
                .startDate(from)
                .endDate(to.plusDays(10))
                .maxStudents(40)
                .build();
        OrganizationSummaryFiltersDto summary = OrganizationSummaryFiltersDto.builder()
                .from(from).to(to).courses(List.of(course)).build();

        ExportJob job = pendingJobOfRequester(jobId);
        job.setRequesterRole("ADMIN");
        job.setCourseId(null);
        job.setExportType(ExportType.ORGANIZATION_SUMMARY);
        job.setFormat(ExportFormat.PDF);
        job.setFilters(OrganizationSummaryColumn.toColumn(summary));

        OrganizationSummaryReportAssembler.ExternalContext context =
                new OrganizationSummaryReportAssembler.ExternalContext(null, List.of(), "America/Argentina/Cordoba", null);
        CourseSummaryItemDto enrichedCourse = course.toBuilder().enrolledStudents(18).build();
        ExportReportMeta baseMeta = new ExportReportMeta(
                "Informe", "Desc", new ExportReportMeta.Organization("UTN FRC", null), "13/11/2026 09:00", List.of());
        ExportReportMeta enrichedMeta = baseMeta.withSubtitle("Organización: utn-frc");
        byte[] pdfBytes = "%PDF-org-summary".getBytes(StandardCharsets.UTF_8);

        when(organizationSummaryAssembler.loadExternalContext(TestOrganizations.ORGANIZATION_ID)).thenReturn(context);
        when(organizationSummaryAssembler.resolveZone(context)).thenReturn(ZoneId.of("America/Argentina/Cordoba"));
        when(organizationSummaryAssembler.countEnrolledByCourse(eq(TestOrganizations.ORGANIZATION_ID), anyList()))
                .thenReturn(Map.of("c-1", 18));
        when(organizationSummaryAssembler.mergeEnrollment(anyList(), eq(Map.of("c-1", 18)), eq(true)))
                .thenReturn(List.of(enrichedCourse));
        when(reportMetaFactory.findOrganization(job)).thenReturn(new ExportReportMeta.Organization("UTN FRC", null));
        when(reportMetaFactory.build(eq(job), any(OffsetDateTime.class), eq(1), any()))
                .thenReturn(baseMeta);
        when(organizationSummaryAssembler.enrichMeta(
                eq(baseMeta), any(OrganizationSummaryFiltersDto.class), eq(context),
                any(OffsetDateTime.class))).thenReturn(enrichedMeta);
        when(pdfStreamGenerator.generatePdfBytes(eq(enrichedMeta), eq(OrganizationSummaryRows.HEADERS), anyList()))
                .thenReturn(pdfBytes);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        assertArrayEquals(pdfBytes, job.getFileContent());
        verify(pdfStreamGenerator).generatePdfBytes(eq(enrichedMeta), eq(OrganizationSummaryRows.HEADERS), anyList());
        verify(tenantContext, atLeastOnce()).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("processExportAsync for ORGANIZATION_SUMMARY keeps running when cohort_roster fails")
    void processExportAsync_organizationSummaryRosterFails_degradesGracefully() {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        LocalDate from = LocalDate.now(ZoneOffset.UTC).minusDays(5);
        LocalDate to = LocalDate.now(ZoneOffset.UTC);
        CourseSummaryItemDto course = CourseSummaryItemDto.builder()
                .id("c-1").name("P4-A").status("DRAFT").startDate(from).endDate(to.plusDays(5)).maxStudents(30).build();
        OrganizationSummaryFiltersDto summary = OrganizationSummaryFiltersDto.builder()
                .from(from).to(to).courses(List.of(course)).build();

        ExportJob job = pendingJobOfRequester(jobId);
        job.setRequesterRole("ADMIN");
        job.setCourseId(null);
        job.setExportType(ExportType.ORGANIZATION_SUMMARY);
        job.setFormat(ExportFormat.PDF);
        job.setFilters(OrganizationSummaryColumn.toColumn(summary));

        OrganizationSummaryReportAssembler.ExternalContext context =
                new OrganizationSummaryReportAssembler.ExternalContext(null, List.of(), null, null);
        ExportReportMeta baseMeta = new ExportReportMeta("Informe", "Desc", ExportReportMeta.Organization.NONE, "", List.of());
        byte[] pdfBytes = "%PDF-degraded".getBytes(StandardCharsets.UTF_8);

        when(organizationSummaryAssembler.loadExternalContext(TestOrganizations.ORGANIZATION_ID)).thenReturn(context);
        when(organizationSummaryAssembler.resolveZone(context)).thenReturn(OrganizationSummaryRows.ZONE);
        when(organizationSummaryAssembler.countEnrolledByCourse(eq(TestOrganizations.ORGANIZATION_ID), anyList()))
                .thenThrow(new IllegalStateException("cohort_roster unavailable"));
        when(organizationSummaryAssembler.mergeEnrollment(anyList(), eq(Map.of()), eq(false)))
                .thenReturn(List.of(course));
        when(reportMetaFactory.findOrganization(job)).thenReturn(ExportReportMeta.Organization.NONE);
        when(reportMetaFactory.build(eq(job), any(OffsetDateTime.class), eq(1), any())).thenReturn(baseMeta);
        when(organizationSummaryAssembler.enrichMeta(
                eq(baseMeta), any(OrganizationSummaryFiltersDto.class), eq(context),
                any(OffsetDateTime.class))).thenReturn(baseMeta);
        when(pdfStreamGenerator.generatePdfBytes(eq(baseMeta), eq(OrganizationSummaryRows.HEADERS), anyList()))
                .thenReturn(pdfBytes);

        // WHEN
        asyncProcessor.processExportAsync(jobId);

        // THEN
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
        assertArrayEquals(pdfBytes, job.getFileContent());
        verify(organizationSummaryAssembler).mergeEnrollment(anyList(), eq(Map.of()), eq(false));
    }
}
