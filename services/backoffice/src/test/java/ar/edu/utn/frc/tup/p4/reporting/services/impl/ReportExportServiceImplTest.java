package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.AuditExportFiltersDto;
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
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriters;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.InvalidReportDefinitionException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.InOrder;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@DisplayName("Report export service")
@ExtendWith(MockitoExtension.class)
class ReportExportServiceImplTest {

    private static final String COURSE_ID = "CS-101";
    private static final String USER_ADMIN = "admin-1";
    private static final String USER_PROF = "prof-1";
    private static final UUID ORGANIZATION_A = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID ORGANIZATION_B = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final String AI_NOT_AVAILABLE =
            "AI_CONSUMPTION_METRICS export is not available yet: AI consumption data from T07 is not integrated";

    @Mock
    private ExportJobRepository exportJobRepository;

    @Mock
    private AsyncReportExportProcessor asyncProcessor;

    @Mock
    private ReportScopeResolver reportScopeResolver;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private ExpiredExportContentPurger expiredExportContentPurger;

    @Mock
    private DynamicExportDefinitionCodec definitionCodec;

    @Mock
    private ExportDataPrecheck dataPrecheck;

    /** Records accepted exports before dispatch. */
    @Mock
    private ExportAuditor exportAuditor;

    private ModelMapper modelMapper;
    private ReportExportServiceImpl reportExportService;

    @BeforeEach
    void setUp() {
        modelMapper = new ModelMapper();
        setOrganizationContext(ORGANIZATION_A);
        reportExportService = new ReportExportServiceImpl(
                exportJobRepository,
                asyncProcessor,
                Optional.of(reportScopeResolver),
                modelMapper,
                new ExportAccessGuard(),
                tenantContext,
                expiredExportContentPurger,
                fileWriters(),
                filterCodec(),
                definitionCodec,
                dataPrecheck,
                exportAuditor
        );
    }

    private static ReportConfigDto definition(final String courseId) {
        return ReportConfigDto.builder().courseId(courseId).metrics(List.of(ReportMetric.APPROVAL_RATE))
                .from(LocalDate.of(2026, 10, 1)).to(LocalDate.of(2026, 10, 28)).build();
    }

    // The codec is a mock: a dynamic export gets the definition it resolves for that user.
    private void stubDefinition(final String requesterId, final ReportConfigDto definition) {
        when(definitionCodec.resolve(eq(ExportType.DYNAMIC_METRICS), any(ExportRequestDto.class), eq(requesterId)))
                .thenReturn(definition);
    }

    /** The real codec, with the same mapper configuration as the application. */
    private static AuditExportFilterCodec filterCodec() {
        return new AuditExportFilterCodec(new ObjectMapper().registerModule(new JavaTimeModule()));
    }

    // The real writers: only their Content-Type is read here, the generators are never called.
    private static ExportFileWriters fileWriters() {
        return new ExportFileWriters(List.of(
                new CsvFileWriter(new CsvStreamGeneratorImpl()),
                new PdfFileWriter(new PdfStreamGeneratorImpl()),
                new ExcelFileWriter(new ExcelStreamGeneratorImpl())));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("requestExport as ADMIN creates pending job and dispatches async execution")
    void requestExport_adminPlatformScope_success() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.DYNAMIC_METRICS)
                .format(ExportFormat.CSV)
                .build();
        stubDefinition(USER_ADMIN, definition(null));

        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ExportJobResponseDto response = reportExportService.requestExport(request);

        // THEN
        assertNotNull(response);
        assertEquals(ExportStatus.PENDING, response.getStatus());
        assertEquals(ExportType.DYNAMIC_METRICS, response.getExportType());
        verify(exportAuditor).requested(any(ExportJob.class), eq(request));
        verify(asyncProcessor).processExportAsync(any(UUID.class));
    }

    /** Audit persistence failures prevent job acceptance. */
    @Test
    @DisplayName("Audit failure prevents asynchronous dispatch and acceptance")
    void requestExport_auditFailure_propagatesBeforeDispatch() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.COHORT_SUMMARY).courseId(COURSE_ID).build();
        when(exportJobRepository.save(any(ExportJob.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(exportAuditor).requested(any(ExportJob.class), eq(request));
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> reportExportService.requestExport(request));
        // THEN
        assertEquals(failure, thrown);
        verifyNoInteractions(asyncProcessor);
    }

    @Test
    @DisplayName("requestExport keeps the language of the request in the job, and Spanish when it names none")
    void requestExport_language_isKeptInTheJob() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        stubDefinition(USER_ADMIN, definition(null));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        reportExportService.requestExport(ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .format(ExportFormat.CSV).language("en").build());
        reportExportService.requestExport(ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .format(ExportFormat.CSV).build());

        // THEN
        ArgumentCaptor<ExportJob> saved = ArgumentCaptor.forClass(ExportJob.class);
        verify(exportJobRepository, times(2)).save(saved.capture());
        assertEquals("en", saved.getAllValues().get(0).getLanguage());
        assertEquals("es", saved.getAllValues().get(1).getLanguage());
    }

    @Test
    @DisplayName("requestExport asks the precheck for rows with the scope of the request before creating the job")
    void requestExport_cohortSummary_runsTheDataPrecheckBeforeSavingTheJob() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.COHORT_SUMMARY)
                .courseId(COURSE_ID)
                .build();
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        reportExportService.requestExport(request);

        // THEN
        InOrder order = inOrder(dataPrecheck, exportJobRepository, exportAuditor, asyncProcessor);
        order.verify(dataPrecheck).requireData(eq(ExportType.COHORT_SUMMARY), eq(COURSE_ID), eq(ORGANIZATION_A),
                any(), isNull());
        order.verify(exportJobRepository).save(any(ExportJob.class));
        order.verify(exportAuditor).requested(any(ExportJob.class), eq(request));
        order.verify(asyncProcessor).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("requestExport for a report with no rows is refused: no job is saved and nothing is dispatched")
    void requestExport_reportWithNoData_throwsAndCreatesNoJob() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.COHORT_SUMMARY)
                .courseId(COURSE_ID)
                .format(ExportFormat.PDF)
                .build();
        doThrow(new BusinessRuleViolationException(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, Map.of(),
                ExportDataPrecheck.NO_DATA_MESSAGE))
                .when(dataPrecheck).requireData(any(), any(), any(), any(), any());

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> reportExportService.requestExport(request));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, thrown.getErrorCode());
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
        verify(asyncProcessor, never()).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("requestExport as PROFESSOR for assigned course resolves scope and dispatches async job")
    void requestExport_professorCourseScope_success() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.COHORT_SUMMARY)
                .courseId(COURSE_ID)
                .build();

        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ExportJobResponseDto response = reportExportService.requestExport(request);

        // THEN
        assertNotNull(response);
        assertEquals(ExportStatus.PENDING, response.getStatus());
        assertEquals(COURSE_ID, response.getCourseId());
        verify(reportScopeResolver).resolve(COURSE_ID);
        verify(asyncProcessor).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("requestExport for COHORT_SUMMARY without courseId fails fast with 400 Bad Request")
    void requestExport_cohortSummaryWithoutCourse_throwsBadRequest() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.COHORT_SUMMARY)
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("requestExport for TEACHER_PANEL without courseId fails fast with 400 Bad Request")
    void requestExport_teacherPanelWithoutCourse_throwsBadRequest() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.TEACHER_PANEL)
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("requestExport for STUDENTS_AT_RISK without courseId fails fast with 400 Bad Request")
    void requestExport_studentsAtRiskWithoutCourse_throwsBadRequest() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.STUDENTS_AT_RISK)
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("Course ID is mandatory for cohort, panel, and students at risk reports", ex.getReason());
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("requestExport for PARAMETERS_AUDIT as non-admin throws AccessDeniedException")
    void requestExport_parametersAuditAsProfessor_throwsAccessDenied() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.PARAMETERS_AUDIT)
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        assertThrows(AccessDeniedException.class, action);
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
        verify(asyncProcessor, never()).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("requestExport for PARAMETERS_AUDIT as ADMIN ignores the course and saves a platform-wide job")
    void requestExport_parametersAuditWithCourse_savesJobWithoutCourse() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.PARAMETERS_AUDIT)
                .courseId(COURSE_ID)
                .build();
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        reportExportService.requestExport(request);

        // THEN
        ArgumentCaptor<ExportJob> saved = ArgumentCaptor.forClass(ExportJob.class);
        verify(exportJobRepository).save(saved.capture());
        assertNull(saved.getValue().getCourseId());
        assertEquals(ExportType.PARAMETERS_AUDIT, saved.getValue().getExportType());
    }

    @Test
    @DisplayName("requestExport for PARAMETERS_AUDIT with filters keeps them in the job by their wire names")
    void requestExport_parametersAuditWithFilters_keepsThemInTheJob() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.PARAMETERS_AUDIT)
                .format(ExportFormat.PDF)
                .filters(AuditExportFiltersDto.builder()
                        .resource("PAR-13")
                        .from(Instant.parse("2026-10-15T03:00:00Z"))
                        .build())
                .build();
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        reportExportService.requestExport(request);

        // THEN
        ArgumentCaptor<ExportJob> saved = ArgumentCaptor.forClass(ExportJob.class);
        verify(exportJobRepository).save(saved.capture());
        assertEquals(Map.of("resource", "PAR-13", "from", "2026-10-15T03:00:00Z"), saved.getValue().getFilters());
        assertEquals(ExportFormat.PDF, saved.getValue().getFormat());
    }

    @Test
    @DisplayName("requestExport for PARAMETERS_AUDIT without filters leaves the job column empty")
    void requestExport_parametersAuditWithoutFilters_storesNoFilters() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.PARAMETERS_AUDIT)
                .build();
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        reportExportService.requestExport(request);

        // THEN
        ArgumentCaptor<ExportJob> saved = ArgumentCaptor.forClass(ExportJob.class);
        verify(exportJobRepository).save(saved.capture());
        assertNull(saved.getValue().getFilters());
    }

    @Test
    @DisplayName("requestExport with filters on another type is refused with 400 and creates no job")
    void requestExport_filtersOnAnotherType_throwsBadRequest() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.COHORT_SUMMARY)
                .courseId(COURSE_ID)
                .filters(AuditExportFiltersDto.builder().resource("PAR-13").build())
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("filters is accepted only for PARAMETERS_AUDIT exports", ex.getReason());
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("requestExport with a period that ends before it starts is refused with 400 and creates no job")
    void requestExport_invertedPeriod_throwsBadRequest() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.PARAMETERS_AUDIT)
                .filters(AuditExportFiltersDto.builder()
                        .from(Instant.parse("2026-10-20T00:00:00Z"))
                        .to(Instant.parse("2026-10-19T23:59:00Z"))
                        .build())
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("filters.from must not be after filters.to", ex.getReason());
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("requestExport with the same instant as from and to is a valid one-instant period")
    void requestExport_samePeriodBounds_isAccepted() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        Instant instant = Instant.parse("2026-10-20T00:00:00Z");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.PARAMETERS_AUDIT)
                .filters(AuditExportFiltersDto.builder().from(instant).to(instant).build())
                .build();
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        reportExportService.requestExport(request);

        // THEN
        verify(exportJobRepository).save(any(ExportJob.class));
    }

    @Test
    @DisplayName("requestExport for platform-wide AI_CONSUMPTION_METRICS as ADMIN is rejected with 501 and creates no job")
    void requestExport_aiConsumptionAsAdmin_throwsNotImplemented() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.AI_CONSUMPTION_METRICS)
                .format(ExportFormat.PDF)
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.NOT_IMPLEMENTED, ex.getStatusCode());
        assertEquals(AI_NOT_AVAILABLE, ex.getReason());
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
        verify(asyncProcessor, never()).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("requestExport for AI_CONSUMPTION_METRICS as PROFESSOR of the course is rejected with 501")
    void requestExport_aiConsumptionAsProfessorOwnCourse_throwsNotImplemented() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.AI_CONSUMPTION_METRICS)
                .courseId(COURSE_ID)
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.NOT_IMPLEMENTED, ex.getStatusCode());
        assertEquals(AI_NOT_AVAILABLE, ex.getReason());
        verify(reportScopeResolver, never()).resolve(any());
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("requestExport throws IllegalArgumentException when request or exportType is null")
    void requestExport_invalidInputs_throwsIllegalArgumentException() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");

        // WHEN
        Executable nullRequestAction = () -> reportExportService.requestExport(null);
        Executable emptyRequestAction = () -> reportExportService.requestExport(new ExportRequestDto());

        // THEN
        assertThrows(IllegalArgumentException.class, nullRequestAction);
        IllegalArgumentException emptyRequest = assertThrows(IllegalArgumentException.class, emptyRequestAction);
        assertEquals("Export request and export_type must not be null", emptyRequest.getMessage());
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("getExportJob allows access to requester and returns projection details without loading blob")
    void getExportJob_ownerAccess_success() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJobSummaryProjection projection = createMockProjection(jobId, USER_PROF, ExportStatus.COMPLETED, 24);
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_A))
                .thenReturn(Optional.of(projection));

        // WHEN
        ExportJobResponseDto response = reportExportService.getExportJob(jobId);

        // THEN
        assertNotNull(response);
        assertEquals(jobId, response.getJobId());
        assertEquals(ExportStatus.COMPLETED, response.getStatus());
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("getExportJob throws AccessDeniedException when non-admin user accesses foreign job")
    void getExportJob_foreignUserAccess_throwsAccessDenied() {
        // GIVEN
        setAuth("other-prof", "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJobSummaryProjection projection = createMockProjection(jobId, USER_PROF, ExportStatus.COMPLETED, 24);
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_A))
                .thenReturn(Optional.of(projection));

        // WHEN
        Executable action = () -> reportExportService.getExportJob(jobId);

        // THEN
        assertThrows(AccessDeniedException.class, action);
    }

    @Test
    @DisplayName("getExportJob throws 404 NOT_FOUND when job does not exist")
    void getExportJob_notFound_throwsNotFound() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        UUID jobId = UUID.randomUUID();
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_A)).thenReturn(Optional.empty());

        // WHEN
        Executable action = () -> reportExportService.getExportJob(jobId);

        // THEN
        BackofficeException ex = assertThrows(BackofficeException.class, action);
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NOT_FOUND, ex.getCode());
    }

    @Test
    @DisplayName("An administrator in organization B cannot read an export job from organization A")
    void getExportJob_foreignOrganization_throwsNotFound() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        setOrganizationContext(ORGANIZATION_B);
        UUID jobId = UUID.randomUUID();
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_B)).thenReturn(Optional.empty());

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> reportExportService.getExportJob(jobId));
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(exportJobRepository).findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_B);
    }

    @Test
    @DisplayName("An administrator in organization B cannot download an export job from organization A")
    void downloadExport_foreignOrganization_throwsNotFound() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        setOrganizationContext(ORGANIZATION_B);
        UUID jobId = UUID.randomUUID();
        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_B)).thenReturn(Optional.empty());

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> reportExportService.downloadExport(jobId));
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(exportJobRepository).findByIdAndOrganizationId(jobId, ORGANIZATION_B);
    }

    @Test
    @DisplayName("downloadExport returns file content when completed and not expired")
    void downloadExport_completedNotExpired_returnsFileContent() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJob job = createMockJob(jobId, USER_PROF, ExportStatus.COMPLETED, 24);
        byte[] expectedContent = "dummy csv".getBytes(StandardCharsets.UTF_8);
        job.setFileContent(expectedContent);
        job.setFileName("test.csv");

        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_A)).thenReturn(Optional.of(job));

        // WHEN
        ExportDownloadDto download = reportExportService.downloadExport(jobId);

        // THEN
        assertNotNull(download);
        assertEquals("test.csv", download.getFileName());
        assertEquals("text/csv; charset=UTF-8", download.getContentType());
        assertArrayEquals(expectedContent, download.getContent());
    }

    @Test
    @DisplayName("downloadExport returns application/pdf content type for PDF jobs")
    void downloadExport_pdfFormat_returnsPdfContentType() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJob job = createMockJob(jobId, USER_PROF, ExportStatus.COMPLETED, 24);
        job.setFormat(ExportFormat.PDF);
        job.setFileName("test.pdf");
        job.setFileContent("%PDF-1.4".getBytes(StandardCharsets.UTF_8));
        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_A)).thenReturn(Optional.of(job));

        // WHEN
        ExportDownloadDto download = reportExportService.downloadExport(jobId);

        // THEN
        assertNotNull(download);
        assertEquals("test.pdf", download.getFileName());
        assertEquals("application/pdf", download.getContentType());
    }

    @Test
    @DisplayName("downloadExport returns excel content type for XLSX jobs")
    void downloadExport_xlsxFormat_returnsExcelContentType() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJob job = createMockJob(jobId, USER_PROF, ExportStatus.COMPLETED, 24);
        job.setFormat(ExportFormat.XLSX);
        job.setFileName("test.xlsx");
        job.setFileContent("PK...".getBytes(StandardCharsets.UTF_8));
        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_A)).thenReturn(Optional.of(job));

        // WHEN
        ExportDownloadDto download = reportExportService.downloadExport(jobId);

        // THEN
        assertNotNull(download);
        assertEquals("test.xlsx", download.getFileName());
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", download.getContentType());
    }

    @Test
    @DisplayName("downloadExport throws 410 GONE when download link has expired and purges binary content")
    void downloadExport_expired_throwsGoneAndPurgesContent() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJob job = createMockJob(jobId, USER_PROF, ExportStatus.COMPLETED, -1);
        job.setFileContent("dummy".getBytes(StandardCharsets.UTF_8));

        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_A)).thenReturn(Optional.of(job));

        // WHEN
        Executable action = () -> reportExportService.downloadExport(jobId);

        // THEN
        BackofficeException ex = assertThrows(BackofficeException.class, action);
        assertEquals(HttpStatus.GONE, ex.getStatusCode());
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_EXPIRED, ex.getCode());
        verify(expiredExportContentPurger).purge(jobId, ORGANIZATION_A);
    }

    @Test
    @DisplayName("downloadExport throws 400 BAD_REQUEST when job is not COMPLETED")
    void downloadExport_pendingJob_throwsBadRequest() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJob job = createMockJob(jobId, USER_PROF, ExportStatus.PENDING, 24);

        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_A)).thenReturn(Optional.of(job));

        // WHEN
        Executable action = () -> reportExportService.downloadExport(jobId);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    @DisplayName("downloadExport throws 404 NOT_FOUND when the job does not exist")
    void downloadExport_notFound_throwsNotFound() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_A)).thenReturn(Optional.empty());

        // WHEN
        Executable action = () -> reportExportService.downloadExport(jobId);

        // THEN
        BackofficeException ex = assertThrows(BackofficeException.class, action);
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NOT_FOUND, ex.getCode());
    }

    @Test
    @DisplayName("downloadExport throws 400 BAD_REQUEST when a COMPLETED job has no file content")
    void downloadExport_completedWithoutContent_throwsBadRequest() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJob job = createMockJob(jobId, USER_PROF, ExportStatus.COMPLETED, 24);
        job.setFileContent(null);

        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_A)).thenReturn(Optional.of(job));

        // WHEN
        Executable action = () -> reportExportService.downloadExport(jobId);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    @DisplayName("requestExport without resolver denies a non-admin requesting the platform")
    void requestExport_withoutResolver_nonAdminPlatform_throwsAccessDenied() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ReportExportServiceImpl serviceWithoutResolver = new ReportExportServiceImpl(
                exportJobRepository, asyncProcessor, Optional.empty(), modelMapper, new ExportAccessGuard(),
                tenantContext, expiredExportContentPurger, fileWriters(), filterCodec(), definitionCodec,
                dataPrecheck, exportAuditor);
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS).build();
        stubDefinition(USER_PROF, definition(null));

        // WHEN
        Executable action = () -> serviceWithoutResolver.requestExport(request);

        // THEN
        assertThrows(AccessDeniedException.class, action);
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("requestExport without resolver lets an admin request the platform")
    void requestExport_withoutResolver_adminPlatform_success() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ReportExportServiceImpl serviceWithoutResolver = new ReportExportServiceImpl(
                exportJobRepository, asyncProcessor, Optional.empty(), modelMapper, new ExportAccessGuard(),
                tenantContext, expiredExportContentPurger, fileWriters(), filterCodec(), definitionCodec,
                dataPrecheck, exportAuditor);
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS).build();
        stubDefinition(USER_ADMIN, definition(null));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ExportJobResponseDto response = serviceWithoutResolver.requestExport(request);

        // THEN
        assertNotNull(response);
        assertEquals(ExportStatus.PENDING, response.getStatus());
        verify(asyncProcessor).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("requestExport without resolver lets a non-admin request a scoped course")
    void requestExport_withoutResolver_nonAdminWithCourse_success() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ReportExportServiceImpl serviceWithoutResolver = new ReportExportServiceImpl(
                exportJobRepository, asyncProcessor, Optional.empty(), modelMapper, new ExportAccessGuard(),
                tenantContext, expiredExportContentPurger, fileWriters(), filterCodec(), definitionCodec,
                dataPrecheck, exportAuditor);
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.DYNAMIC_METRICS).courseId(COURSE_ID).build();
        stubDefinition(USER_PROF, definition(COURSE_ID));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ExportJobResponseDto response = serviceWithoutResolver.requestExport(request);

        // THEN
        assertNotNull(response);
        assertEquals(COURSE_ID, response.getCourseId());
        verify(asyncProcessor).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("getExportJob marks an expired non-expired job as EXPIRED and answers EXPIRED")
    void getExportJob_expiredNotYetExpired_marksExpiredAndReturnsExpired() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJobSummaryProjection projection = createMockProjection(jobId, USER_PROF, ExportStatus.COMPLETED, -1);
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_A))
                .thenReturn(Optional.of(projection));

        // WHEN
        ExportJobResponseDto response = reportExportService.getExportJob(jobId);

        // THEN
        assertEquals(ExportStatus.EXPIRED, response.getStatus());
        verify(exportJobRepository).updateStatus(jobId, ExportStatus.EXPIRED);
    }

    @Test
    @DisplayName("getExportJob does not update a job already marked EXPIRED")
    void getExportJob_expiredAlreadyExpired_doesNotUpdate() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        UUID jobId = UUID.randomUUID();
        ExportJobSummaryProjection projection = createMockProjection(jobId, USER_PROF, ExportStatus.EXPIRED, -1);
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_A))
                .thenReturn(Optional.of(projection));

        // WHEN
        ExportJobResponseDto response = reportExportService.getExportJob(jobId);

        // THEN
        assertEquals(ExportStatus.EXPIRED, response.getStatus());
        verify(exportJobRepository, never()).updateStatus(any(UUID.class), any(ExportStatus.class));
    }

    @Test
    @DisplayName("requestExport with a null format defaults the job to CSV")
    void requestExport_nullFormat_defaultsToCsv() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.DYNAMIC_METRICS)
                .format(null)
                .build();
        stubDefinition(USER_ADMIN, definition(null));
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ExportJobResponseDto response = reportExportService.requestExport(request);

        // THEN
        assertEquals(ExportFormat.CSV, response.getFormat());
    }

    @Test
    @DisplayName("requestExport for a dynamic export takes its course from the definition and saves it in the job")
    void requestExport_dynamicMetrics_savesTheDefinitionAndTakesTheCourseFromIt() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ReportConfigDto definition = definition(COURSE_ID);
        Map<String, Object> column = Map.of("course_id", COURSE_ID);
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS)
                .format(ExportFormat.XLSX).config(definition).build();
        stubDefinition(USER_ADMIN, definition);
        when(definitionCodec.toColumn(definition)).thenReturn(column);
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ExportJobResponseDto response = reportExportService.requestExport(request);

        // THEN
        ArgumentCaptor<ExportJob> saved = ArgumentCaptor.forClass(ExportJob.class);
        verify(exportJobRepository).save(saved.capture());
        assertEquals(COURSE_ID, saved.getValue().getCourseId());
        assertEquals(ORGANIZATION_A, saved.getValue().getOrganizationId());
        assertEquals(column, saved.getValue().getReportDefinition());
        assertEquals(COURSE_ID, response.getCourseId());
        verify(reportScopeResolver).resolve(COURSE_ID);
    }

    @Test
    @DisplayName("requestExport for another type leaves the report definition of the job empty")
    void requestExport_otherType_keepsTheReportDefinitionEmpty() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.COHORT_SUMMARY)
                .courseId(COURSE_ID).build();
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        reportExportService.requestExport(request);

        // THEN
        ArgumentCaptor<ExportJob> saved = ArgumentCaptor.forClass(ExportJob.class);
        verify(exportJobRepository).save(saved.capture());
        assertNull(saved.getValue().getReportDefinition());
        verify(definitionCodec).resolve(ExportType.COHORT_SUMMARY, request, USER_ADMIN);
    }

    @Test
    @DisplayName("requestExport with a definition the codec refuses creates no job and dispatches nothing")
    void requestExport_definitionRefused_createsNoJob() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS).build();
        when(definitionCodec.resolve(eq(ExportType.DYNAMIC_METRICS), any(ExportRequestDto.class), eq(USER_ADMIN)))
                .thenThrow(new InvalidReportDefinitionException(BackofficeErrorCode.BACKOFFICE_REPORT_SOURCE_AMBIGUOUS,
                        Map.of(), "Exactly one of template_id or config is required"));

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        assertThrows(InvalidReportDefinitionException.class, action);
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
        verify(asyncProcessor, never()).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("requestExport for a dynamic export of a course the professor may not read is denied, no job")
    void requestExport_dynamicProfessorForeignCourse_isDeniedAndCreatesNoJob() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS).build();
        stubDefinition(USER_PROF, definition(COURSE_ID));
        when(reportScopeResolver.resolve(COURSE_ID)).thenThrow(new AccessDeniedException("Not your course"));

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        assertThrows(AccessDeniedException.class, action);
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
        verify(asyncProcessor, never()).processExportAsync(any(UUID.class));
    }

    @Test
    @DisplayName("requestExport for a dynamic export with no course is denied to a professor, no job")
    void requestExport_dynamicProfessorWithoutCourse_isDeniedAndCreatesNoJob() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder().exportType(ExportType.DYNAMIC_METRICS).build();
        stubDefinition(USER_PROF, definition(null));
        when(reportScopeResolver.resolve(null)).thenThrow(new AccessDeniedException("Organization scope is for admins"));

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        assertThrows(AccessDeniedException.class, action);
        verify(exportJobRepository, never()).save(any(ExportJob.class));
        verifyNoInteractions(exportAuditor);
    }

    @Test
    @DisplayName("requestExport for COHORT_SUMMARY with a blank courseId fails with 400 Bad Request")
    void requestExport_blankCourseForCohortSummary_throwsBadRequest() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.COHORT_SUMMARY)
                .courseId("   ")
                .build();

        // WHEN
        Executable action = () -> reportExportService.requestExport(request);

        // THEN
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    @DisplayName("requestExport trims surrounding whitespace from the courseId")
    void requestExport_courseIdWithWhitespace_isTrimmed() {
        // GIVEN
        setAuth(USER_PROF, "ROLE_PROFESSOR");
        ExportRequestDto request = ExportRequestDto.builder()
                .exportType(ExportType.COHORT_SUMMARY)
                .courseId("  " + COURSE_ID + "  ")
                .build();
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        ExportJobResponseDto response = reportExportService.requestExport(request);

        // THEN
        assertEquals(COURSE_ID, response.getCourseId());
        verify(reportScopeResolver).resolve(COURSE_ID);
    }

    // ---- Platform summaries: only the caller's own, asked from the platform -------------------

    @Test
    @DisplayName("getPlatformSummaryJob returns the platform summary the caller requested, under the route organization")
    void getPlatformSummaryJob_ownPlatformSummary_returnsIt() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        UUID jobId = UUID.randomUUID();
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_B))
                .thenReturn(Optional.of(platformProjection(jobId, USER_ADMIN, ExportType.ORGANIZATION_SUMMARY,
                        OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE)));

        // WHEN
        ExportJobResponseDto response = reportExportService.getPlatformSummaryJob(ORGANIZATION_B, jobId);

        // THEN
        assertEquals(jobId, response.getJobId());
        verify(tenantContext).apply(ReportScope.forOrganization(ORGANIZATION_B));
    }

    @Test
    @DisplayName("getPlatformSummaryJob hides any other job of the organization, even from an ADMIN")
    void getPlatformSummaryJob_notAPlatformSummary_throwsNotFound() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        UUID jobId = UUID.randomUUID();
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_B))
                .thenReturn(Optional.of(platformProjection(jobId, USER_ADMIN, ExportType.COHORT_SUMMARY,
                        OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE)));

        // WHEN
        BackofficeException exception = assertThrows(BackofficeException.class,
                () -> reportExportService.getPlatformSummaryJob(ORGANIZATION_B, jobId));

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NOT_FOUND, exception.getCode());
    }

    @Test
    @DisplayName("getPlatformSummaryJob hides the platform summary of another administrator")
    void getPlatformSummaryJob_otherRequester_throwsNotFound() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        UUID jobId = UUID.randomUUID();
        when(exportJobRepository.findSummaryByIdAndOrganizationId(jobId, ORGANIZATION_B))
                .thenReturn(Optional.of(platformProjection(jobId, "other-admin", ExportType.ORGANIZATION_SUMMARY,
                        OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE)));

        // WHEN / THEN
        BackofficeException exception = assertThrows(BackofficeException.class,
                () -> reportExportService.getPlatformSummaryJob(ORGANIZATION_B, jobId));
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    @DisplayName("downloadPlatformSummary returns the PDF of the caller's platform summary")
    void downloadPlatformSummary_ownCompletedSummary_returnsTheFile() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        UUID jobId = UUID.randomUUID();
        ExportJob job = createMockJob(jobId, USER_ADMIN, ExportStatus.COMPLETED, 24);
        job.setExportType(ExportType.ORGANIZATION_SUMMARY);
        job.setRequesterRole(OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE);
        job.setFormat(ExportFormat.PDF);
        job.setFileName("summary.pdf");
        job.setFileContent(new byte[] {1, 2, 3});
        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_B)).thenReturn(Optional.of(job));

        // WHEN
        ExportDownloadDto download = reportExportService.downloadPlatformSummary(ORGANIZATION_B, jobId);

        // THEN
        assertEquals("summary.pdf", download.getFileName());
        assertEquals("application/pdf", download.getContentType());
        assertArrayEquals(new byte[] {1, 2, 3}, download.getContent());
    }

    @Test
    @DisplayName("downloadPlatformSummary hides a summary that an organization session requested")
    void downloadPlatformSummary_organizationSessionSummary_throwsNotFound() {
        // GIVEN
        setAuth(USER_ADMIN, "ROLE_ADMIN");
        UUID jobId = UUID.randomUUID();
        ExportJob job = createMockJob(jobId, USER_ADMIN, ExportStatus.COMPLETED, 24);
        job.setExportType(ExportType.ORGANIZATION_SUMMARY);
        job.setRequesterRole("ADMIN");
        when(exportJobRepository.findByIdAndOrganizationId(jobId, ORGANIZATION_B)).thenReturn(Optional.of(job));

        // WHEN / THEN
        BackofficeException exception = assertThrows(BackofficeException.class,
                () -> reportExportService.downloadPlatformSummary(ORGANIZATION_B, jobId));
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    private ExportJobSummaryProjection platformProjection(UUID jobId, String requesterId, ExportType type,
                                                          String requesterRole) {
        ExportJobSummaryProjection base = createMockProjection(jobId, requesterId, ExportStatus.COMPLETED, 24);
        return new ExportJobSummaryProjection() {
            @Override public UUID getId() { return base.getId(); }
            @Override public String getRequesterId() { return base.getRequesterId(); }
            @Override public String getRequesterRole() { return requesterRole; }
            @Override public String getCourseId() { return null; }
            @Override public ExportType getExportType() { return type; }
            @Override public ExportFormat getFormat() { return ExportFormat.PDF; }
            @Override public ExportStatus getStatus() { return base.getStatus(); }
            @Override public String getFileName() { return "summary.pdf"; }
            @Override public String getErrorMessage() { return null; }
            @Override public String getDownloadUrl() { return base.getDownloadUrl(); }
            @Override public OffsetDateTime getExpiresAt() { return base.getExpiresAt(); }
            @Override public OffsetDateTime getCreatedAt() { return base.getCreatedAt(); }
            @Override public OffsetDateTime getCompletedAt() { return base.getCompletedAt(); }
        };
    }

    private void setAuth(String username, String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(username, null, List.of(new SimpleGrantedAuthority(role)))
        );
    }

    private static void setOrganizationContext(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private ExportJob createMockJob(UUID jobId, String requesterId, ExportStatus status, int hoursToExpire) {
        ExportJob job = new ExportJob();
        job.setId(jobId);
        job.setRequesterId(requesterId);
        job.setRequesterRole("PROFESSOR");
        job.setExportType(ExportType.COHORT_SUMMARY);
        job.setFormat(ExportFormat.CSV);
        job.setStatus(status);
        job.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC).minusHours(1));
        job.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(hoursToExpire));
        job.setDownloadUrl("/api/backoffice/reports/exports/" + jobId + "/download");
        return job;
    }

    private ExportJobSummaryProjection createMockProjection(UUID jobId, String requesterId, ExportStatus status, int hours) {
        return new ExportJobSummaryProjection() {
            @Override public UUID getId() { return jobId; }
            @Override public String getRequesterId() { return requesterId; }
            @Override public String getRequesterRole() { return "PROFESSOR"; }
            @Override public String getCourseId() { return COURSE_ID; }
            @Override public ExportType getExportType() { return ExportType.COHORT_SUMMARY; }
            @Override public ExportFormat getFormat() { return ExportFormat.CSV; }
            @Override public ExportStatus getStatus() { return status; }
            @Override public String getFileName() { return "test.csv"; }
            @Override public String getErrorMessage() { return null; }
            @Override public String getDownloadUrl() { return "/api/backoffice/reports/exports/" + jobId + "/download"; }
            @Override public OffsetDateTime getExpiresAt() { return OffsetDateTime.now(ZoneOffset.UTC).plusHours(hours); }
            @Override public OffsetDateTime getCreatedAt() { return OffsetDateTime.now(ZoneOffset.UTC).minusHours(1); }
            @Override public OffsetDateTime getCompletedAt() { return OffsetDateTime.now(ZoneOffset.UTC); }
        };
    }
}
