package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ExternalServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.CourseSummaryItemDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.OrganizationSummaryFiltersDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PlatformOrganizationSummaryRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ExportJobRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AsyncReportExportProcessor;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.CourseOrganizationVerifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for OrganizationSummaryExportService")
class OrganizationSummaryExportServiceTest {

    private static final UUID SESSION_ORG = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID OTHER_ORG = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final String COURSE_ID = "40000000-0000-4000-8000-000000000004";
    private static final String OUTSIDE_COURSE_ID = "50000000-0000-4000-8000-000000000005";
    private static final String USER_ID = "30000000-0000-4000-8000-000000000003";
    private static final LocalDate TODAY = LocalDate.now(OrganizationSummaryRows.ZONE);

    @Mock
    private ExportJobRepository exportJobRepository;
    @Mock
    private AsyncReportExportProcessor asyncProcessor;
    @Mock
    private ModelMapper modelMapper;
    @Mock
    private ExportAccessGuard accessGuard;
    @Mock
    private TenantContext tenantContext;
    @Mock
    private OrganizationStatusRepository organizationStatusRepository;
    @Mock
    private PermissionEvaluator permissionEvaluator;
    @Mock
    private CourseOrganizationVerifier courseVerifier;
    @Mock
    private PlatformTransactionManager transactionManager;

    /** Records accepted exports before dispatch. */
    @Mock
    private ExportAuditor exportAuditor;

    private final AuthzProperties authzProperties = new AuthzProperties();

    private OrganizationSummaryExportService service;

    @BeforeEach
    void setUp() {
        authzProperties.getHeaders().setPrincipalType("X-Principal-Type");
        authzProperties.getHeaders().setUserId("X-User-Id");
        authzProperties.getHeaders().setOrganizationId(OrganizationContext.ORGANIZATION_HEADER);
        authzProperties.getHeaders().setRoles("X-User-Roles");
        service = new OrganizationSummaryExportService(exportJobRepository, asyncProcessor, modelMapper,
                accessGuard, tenantContext, organizationStatusRepository, permissionEvaluator, authzProperties,
                courseVerifier, transactionManager, exportAuditor);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    // ---- Organization session: the organization comes from the token ---------------------

    @Test
    @DisplayName("An organization session exports its own organization without naming it")
    void requestExport_organizationSession_storesJobUnderSessionOrganization() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(true);
        acceptJobs(SESSION_ORG);

        // WHEN
        ExportJobResponseDto response = service.requestExport(request(null, ExportFormat.PDF));

        // THEN
        ExportJob saved = savedJob();
        assertEquals(SESSION_ORG, saved.getOrganizationId());
        assertEquals(ExportType.ORGANIZATION_SUMMARY, saved.getExportType());
        assertEquals("ADMIN", saved.getRequesterRole());
        verify(tenantContext).apply(ReportScope.forOrganization(SESSION_ORG));
        verify(permissionEvaluator).require(any(), eq(BackofficePermissions.ORGANIZATION_REPORTS_READ),
                eq(new String[] {"ADMIN"}));
        verify(exportAuditor).requested(saved, null);
        verify(asyncProcessor).processExportAsync(saved.getId());
        assertSame(expectedResponse, response);
    }

    @Test
    @DisplayName("An organization session may name its own organization in the request")
    void requestExport_organizationSessionNamingItself_isAccepted() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(true);
        acceptJobs(SESSION_ORG);

        // WHEN
        service.requestExport(request(SESSION_ORG, ExportFormat.PDF));

        // THEN
        assertEquals(SESSION_ORG, savedJob().getOrganizationId());
    }

    @Test
    @DisplayName("An organization session naming another organization is refused with ORGANIZATION_MISMATCH")
    void requestExport_organizationSessionNamingAnother_throwsMismatch() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));

        // WHEN
        BackofficeException exception = assertThrows(BackofficeException.class,
                () -> service.requestExport(request(OTHER_ORG, ExportFormat.PDF)));

        // THEN
        assertEquals(403, exception.getStatusCode().value());
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, exception.getErrorCode());
        verifyNoInteractions(exportAuditor, exportJobRepository, tenantContext, asyncProcessor);
    }

    @Test
    @DisplayName("An organization session without the organization reports permission is denied")
    void requestExport_organizationSessionWithoutPermission_throwsAccessDenied() {
        // GIVEN
        session(SESSION_ORG, "PROFESSOR");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_PROFESSOR"));
        doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(), eq(BackofficePermissions.ORGANIZATION_REPORTS_READ), any(String[].class));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class,
                () -> service.requestExport(request(null, ExportFormat.PDF)));
        verifyNoInteractions(exportAuditor, exportJobRepository, tenantContext, asyncProcessor);
    }

    @Test
    @DisplayName("A permitted caller who is not ADMIN keeps its own role on the job")
    void requestExport_organizationSessionGestor_storesItsRole() {
        // GIVEN
        session(SESSION_ORG, "GESTOR");
        Authentication caller = caller("ROLE_GESTOR");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(false);
        acceptJobs(SESSION_ORG);

        // WHEN
        service.requestExport(request(null, ExportFormat.PDF));

        // THEN
        assertEquals("GESTOR", savedJob().getRequesterRole());
    }

    @Test
    @DisplayName("A permitted caller without any role is stored with a role that grants nothing")
    void requestExport_organizationSessionWithoutRole_storesNeutralRole() {
        // GIVEN
        session(SESSION_ORG, "");
        Authentication caller = caller("SCOPE_reports");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(false);
        acceptJobs(SESSION_ORG);

        // WHEN
        service.requestExport(request(null, ExportFormat.PDF));

        // THEN
        assertEquals("NONE", savedJob().getRequesterRole());
    }

    @Test
    @DisplayName("An organization summary other than PDF is refused with 400")
    void requestExport_organizationSessionCsv_throwsBadRequest() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));

        // WHEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.requestExport(request(null, ExportFormat.CSV)));

        // THEN
        assertEquals(400, exception.getStatusCode().value());
        verifyNoInteractions(exportAuditor, exportJobRepository);
    }

    @Test
    @DisplayName("A platform session on the organization route is denied: it has a route of its own")
    void requestExport_platformSession_throwsAccessDenied() {
        // GIVEN
        session(null, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class,
                () -> service.requestExport(request(OTHER_ORG, ExportFormat.PDF)));
        verifyNoInteractions(exportAuditor, exportJobRepository, tenantContext, courseVerifier, permissionEvaluator);
    }

    @Test
    @DisplayName("An organization missing from the lifecycle read model gets 404")
    void requestExport_unknownOrganization_throwsNotFound() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(SESSION_ORG)).thenReturn(false);

        // WHEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.requestExport(request(null, ExportFormat.PDF)));

        // THEN
        assertEquals(404, exception.getStatusCode().value());
        verifyNoInteractions(exportAuditor, exportJobRepository, tenantContext);
    }

    // ---- Courses must belong to the organization -----------------------------------------

    @Test
    @DisplayName("Every selected course is verified against the resolved organization")
    void requestExport_selectedCourses_areVerifiedAgainstOrganization() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(true);
        acceptJobs(SESSION_ORG);

        // WHEN
        service.requestExport(request(null, ExportFormat.PDF));

        // THEN
        verify(courseVerifier).requireAllInOrganization(coursesWithIds(COURSE_ID), eq(SESSION_ORG));
        verify(exportJobRepository).save(any(ExportJob.class));
    }

    @Test
    @DisplayName("Only the courses the summary selects are verified")
    void requestExport_courseOutsidePeriod_isNotVerified() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(true);
        acceptJobs(SESSION_ORG);
        ExportRequestDto request = request(null, ExportFormat.PDF);
        request.getOrganizationSummary().setCourses(List.of(
                request.getOrganizationSummary().getCourses().get(0),
                CourseSummaryItemDto.builder()
                        .id(OUTSIDE_COURSE_ID)
                        .name("Old")
                        .status("FINISHED")
                        .startDate(TODAY.minusDays(400))
                        .endDate(TODAY.minusDays(300))
                        .build()));

        // WHEN
        service.requestExport(request);

        // THEN
        verify(courseVerifier).requireAllInOrganization(coursesWithIds(COURSE_ID), eq(SESSION_ORG));
    }

    @Test
    @DisplayName("The job stores the name, status and dates Courses answers, not the ones sent")
    @SuppressWarnings("unchecked")
    void requestExport_verifiedCourses_storeTheDataOfCourses() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(true);
        acceptJobs(SESSION_ORG);
        CourseSummaryItemDto described = CourseSummaryItemDto.builder()
                .id(COURSE_ID)
                .name("Programacion IV - Comision A")
                .status("ARCHIVED")
                .startDate(TODAY.minusDays(5))
                .endDate(TODAY.plusDays(90))
                .build();
        when(courseVerifier.requireAllInOrganization(any(), eq(SESSION_ORG))).thenReturn(List.of(described));

        // WHEN
        service.requestExport(request(null, ExportFormat.PDF));

        // THEN
        Map<String, Object> filters = (Map<String, Object>) savedJob().getFilters();
        List<Map<String, Object>> courses = (List<Map<String, Object>>) filters.get("courses");
        assertEquals(1, courses.size());
        assertEquals("Programacion IV - Comision A", courses.get(0).get("name"));
        assertEquals("ARCHIVED", courses.get(0).get("status"));
        assertEquals(TODAY.minusDays(5).toString(), courses.get(0).get("start_date"));
    }

    @Test
    @DisplayName("A course whose real dates fall out of the period leaves nothing to print: 422")
    void requestExport_verifiedDatesOutsidePeriod_throwsNoData() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(organizationStatusRepository.exists(SESSION_ORG)).thenReturn(true);
        when(courseVerifier.requireAllInOrganization(any(), eq(SESSION_ORG))).thenReturn(List.of(
                CourseSummaryItemDto.builder()
                        .id(COURSE_ID)
                        .name("Old")
                        .startDate(TODAY.minusDays(400))
                        .endDate(TODAY.minusDays(300))
                        .build()));

        // WHEN
        BusinessRuleViolationException exception = assertThrows(BusinessRuleViolationException.class,
                () -> service.requestExport(request(null, ExportFormat.PDF)));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, exception.getErrorCode());
        verifyNoInteractions(exportAuditor, exportJobRepository, tenantContext, asyncProcessor, transactionManager);
    }

    @Test
    @DisplayName("The courses are verified before the transaction that stores the job opens")
    void requestExport_courses_areVerifiedBeforeTheTransaction() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(true);
        acceptJobs(SESSION_ORG);

        // WHEN
        service.requestExport(request(null, ExportFormat.PDF));

        // THEN
        InOrder order = inOrder(courseVerifier, transactionManager, tenantContext, exportJobRepository, exportAuditor);
        order.verify(courseVerifier).requireAllInOrganization(any(), eq(SESSION_ORG));
        order.verify(transactionManager).getTransaction(any());
        order.verify(tenantContext).apply(ReportScope.forOrganization(SESSION_ORG));
        order.verify(exportJobRepository).save(any(ExportJob.class));
        order.verify(exportAuditor).requested(any(ExportJob.class), eq(null));
    }

    @Test
    @DisplayName("A course of another organization gets 403 and no job is stored")
    void requestExport_foreignCourse_throwsMismatchAndStoresNothing() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(SESSION_ORG)).thenReturn(true);
        doThrow(new BackofficeException(HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_MISMATCH,
                Map.of("field", "organization_summary.courses"), "courses do not belong"))
                .when(courseVerifier).requireAllInOrganization(any(), eq(SESSION_ORG));

        // WHEN
        BackofficeException exception = assertThrows(BackofficeException.class,
                () -> service.requestExport(request(null, ExportFormat.PDF)));

        // THEN
        assertEquals(BackofficeErrorCode.ORGANIZATION_MISMATCH, exception.getErrorCode());
        verifyNoInteractions(exportAuditor, exportJobRepository, tenantContext, asyncProcessor);
    }

    @Test
    @DisplayName("Courses service down gets 503 and no job is stored")
    void requestExport_courseServiceDown_throwsUnavailableAndStoresNothing() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(SESSION_ORG)).thenReturn(true);
        doThrow(new ExternalServiceUnavailableException("course-service", "down", null))
                .when(courseVerifier).requireAllInOrganization(any(), eq(SESSION_ORG));

        // WHEN
        ExternalServiceUnavailableException exception = assertThrows(ExternalServiceUnavailableException.class,
                () -> service.requestExport(request(null, ExportFormat.PDF)));

        // THEN
        assertEquals(503, exception.getStatusCode().value());
        verifyNoInteractions(exportAuditor, exportJobRepository, tenantContext, asyncProcessor);
    }

    @Test
    @DisplayName("With the verification off the job is accepted and no course is looked up")
    void requestExport_verificationOff_acceptsTheJob() {
        // GIVEN
        service = new OrganizationSummaryExportService(exportJobRepository, asyncProcessor, modelMapper,
                accessGuard, tenantContext, organizationStatusRepository, permissionEvaluator, authzProperties,
                new UnverifiedCourseOrganizationVerifier(), transactionManager, exportAuditor);
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(true);
        acceptJobs(SESSION_ORG);

        // WHEN
        ExportJobResponseDto response = service.requestExport(request(null, ExportFormat.PDF));

        // THEN
        assertSame(expectedResponse, response);
        assertEquals(SESSION_ORG, savedJob().getOrganizationId());
        verifyNoInteractions(courseVerifier);
    }

    /** Audit failures roll back the short acceptance transaction. */
    @Test
    @DisplayName("Summary audit failure rolls back and prevents dispatch")
    void requestExport_auditFailure_rollsBackAndDoesNotDispatch() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        Authentication caller = caller("ROLE_ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller);
        when(accessGuard.isAdmin(caller)).thenReturn(true);
        when(organizationStatusRepository.exists(SESSION_ORG)).thenReturn(true);
        when(courseVerifier.requireAllInOrganization(any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(exportJobRepository.save(any(ExportJob.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(exportAuditor).requested(any(ExportJob.class), eq(null));
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.requestExport(request(null, ExportFormat.PDF)));
        // THEN
        assertSame(failure, thrown);
        verify(transactionManager).rollback(any());
        verifyNoInteractions(asyncProcessor, modelMapper);
    }

    // ---- Platform route: the organization comes from the path, the courses from Courses ---

    @Test
    @DisplayName("The platform route stores the courses of the organization that Courses lists for the period")
    void requestPlatformExport_platformSession_storesCoursesReadFromCourses() {
        // GIVEN
        session(null, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        LocalDate from = TODAY.minusDays(29);
        acceptPlatformJobs(from, TODAY, List.of(
                course(COURSE_ID, TODAY.minusDays(10), TODAY.plusDays(60)),
                course(OUTSIDE_COURSE_ID, TODAY.minusDays(400), TODAY.minusDays(300))));

        // WHEN
        ExportJobResponseDto response = service.requestPlatformExport(OTHER_ORG, platformRequest(TODAY));

        // THEN
        ExportJob saved = savedJob();
        assertEquals(OTHER_ORG, saved.getOrganizationId());
        assertEquals(OrganizationSummaryExportService.PLATFORM_REQUESTER_ROLE, saved.getRequesterRole());
        assertEquals("/api/backoffice/platform/organizations/" + OTHER_ORG + "/summary-exports/"
                + saved.getId() + "/download", saved.getDownloadUrl());
        assertEquals(List.of(COURSE_ID), storedCourseIds(saved));
        verify(courseVerifier).listOrganizationCoursesForPeriod(OTHER_ORG, from, TODAY);
        verify(tenantContext).apply(ReportScope.forOrganization(OTHER_ORG));
        verify(exportAuditor).requested(saved, null);
        verify(asyncProcessor).processExportAsync(saved.getId());
        verifyNoInteractions(permissionEvaluator);
        assertSame(expectedResponse, response);
    }

    @Test
    @DisplayName("An organization session cannot use the platform route")
    void requestPlatformExport_organizationSession_throwsAccessDenied() {
        // GIVEN
        session(SESSION_ORG, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class,
                () -> service.requestPlatformExport(OTHER_ORG, platformRequest(TODAY)));
        verifyNoInteractions(exportAuditor, courseVerifier, exportJobRepository);
    }

    @Test
    @DisplayName("The platform route on an unknown organization gets 404 and reads no course")
    void requestPlatformExport_unknownOrganization_throwsNotFound() {
        // GIVEN
        session(null, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(OTHER_ORG)).thenReturn(false);

        // WHEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.requestPlatformExport(OTHER_ORG, platformRequest(TODAY)));

        // THEN
        assertEquals(404, exception.getStatusCode().value());
        verifyNoInteractions(exportAuditor, courseVerifier, exportJobRepository);
    }

    @Test
    @DisplayName("A platform period that ends in the future gets 400 before any course is read")
    void requestPlatformExport_futurePeriod_throwsBadRequest() {
        // GIVEN
        session(null, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(OTHER_ORG)).thenReturn(true);

        // WHEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.requestPlatformExport(OTHER_ORG, platformRequest(TODAY.plusDays(1))));

        // THEN
        assertEquals(400, exception.getStatusCode().value());
        verifyNoInteractions(exportAuditor, courseVerifier, exportJobRepository);
    }

    @Test
    @DisplayName("A platform period without courses gets 422 and stores nothing")
    void requestPlatformExport_noCourseInPeriod_throwsNoData() {
        // GIVEN
        session(null, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(OTHER_ORG)).thenReturn(true);
        when(courseVerifier.listOrganizationCoursesForPeriod(OTHER_ORG, TODAY.minusDays(29), TODAY))
                .thenReturn(List.of());

        // WHEN
        BusinessRuleViolationException exception = assertThrows(BusinessRuleViolationException.class,
                () -> service.requestPlatformExport(OTHER_ORG, platformRequest(TODAY)));

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_EXPORT_NO_DATA, exception.getErrorCode());
        verifyNoInteractions(exportAuditor, exportJobRepository, transactionManager);
    }

    @Test
    @DisplayName("A platform period with more than 200 courses gets 400 and stores nothing")
    void requestPlatformExport_moreThanTwoHundredCourses_throwsBadRequest() {
        // GIVEN
        session(null, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(OTHER_ORG)).thenReturn(true);
        List<CourseSummaryItemDto> many = new ArrayList<>();
        for (int index = 0; index <= OrganizationSummaryFiltersDto.MAX_COURSES; index++) {
            many.add(course(new UUID(1L, index).toString(), TODAY.minusDays(1), TODAY.plusDays(30)));
        }
        when(courseVerifier.listOrganizationCoursesForPeriod(eq(OTHER_ORG), any(), any())).thenReturn(many);

        // WHEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.requestPlatformExport(OTHER_ORG, platformRequest(TODAY)));

        // THEN
        assertEquals(400, exception.getStatusCode().value());
        verifyNoInteractions(exportAuditor, exportJobRepository, transactionManager);
    }

    @Test
    @DisplayName("Courses down on the platform route gets 503 and stores nothing")
    void requestPlatformExport_courseServiceDown_throwsUnavailable() {
        // GIVEN
        session(null, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(OTHER_ORG)).thenReturn(true);
        doThrow(new ExternalServiceUnavailableException("course-service", "down", null))
                .when(courseVerifier).listOrganizationCoursesForPeriod(eq(OTHER_ORG), any(), any());

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class,
                () -> service.requestPlatformExport(OTHER_ORG, platformRequest(TODAY)));
        verifyNoInteractions(exportAuditor, exportJobRepository, transactionManager);
    }

    @Test
    @DisplayName("With the verification off the platform route cannot read the courses: 503")
    void requestPlatformExport_verificationOff_throwsUnavailable() {
        // GIVEN
        service = new OrganizationSummaryExportService(exportJobRepository, asyncProcessor, modelMapper,
                accessGuard, tenantContext, organizationStatusRepository, permissionEvaluator, authzProperties,
                new UnverifiedCourseOrganizationVerifier(), transactionManager, exportAuditor);
        session(null, "ADMIN");
        when(accessGuard.currentCaller()).thenReturn(caller("ROLE_ADMIN"));
        when(organizationStatusRepository.exists(OTHER_ORG)).thenReturn(true);

        // WHEN / THEN
        assertThrows(ExternalServiceUnavailableException.class,
                () -> service.requestPlatformExport(OTHER_ORG, platformRequest(TODAY)));
        verifyNoInteractions(exportAuditor, exportJobRepository);
    }

    // ---- Helpers ---------------------------------------------------------------------------

    private void acceptPlatformJobs(LocalDate from, LocalDate to, List<CourseSummaryItemDto> read) {
        when(organizationStatusRepository.exists(OTHER_ORG)).thenReturn(true);
        when(courseVerifier.listOrganizationCoursesForPeriod(OTHER_ORG, from, to)).thenReturn(read);
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(modelMapper.map(any(ExportJob.class), eq(ExportJobResponseDto.class))).thenReturn(expectedResponse);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> storedCourseIds(ExportJob job) {
        Map<String, Object> filters = (Map<String, Object>) job.getFilters();
        return ((List<Map<String, Object>>) filters.get("courses")).stream()
                .map(course -> course.get("id"))
                .toList();
    }

    private static CourseSummaryItemDto course(String id, LocalDate start, LocalDate end) {
        return CourseSummaryItemDto.builder().id(id).name("Course " + id).status("ACTIVE")
                .startDate(start).endDate(end).build();
    }

    private static PlatformOrganizationSummaryRequestDto platformRequest(LocalDate to) {
        return PlatformOrganizationSummaryRequestDto.builder().from(TODAY.minusDays(29)).to(to).build();
    }

    private final ExportJobResponseDto expectedResponse = new ExportJobResponseDto();

    // The verifier answers the courses as they came; a test that needs other data stubs it again.
    private void acceptJobs(UUID organizationId) {
        lenient().when(courseVerifier.requireAllInOrganization(any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(organizationStatusRepository.exists(organizationId)).thenReturn(true);
        when(exportJobRepository.save(any(ExportJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(modelMapper.map(any(ExportJob.class), eq(ExportJobResponseDto.class))).thenReturn(expectedResponse);
    }

    private static List<CourseSummaryItemDto> coursesWithIds(String... ids) {
        return argThat(courses -> courses.stream().map(CourseSummaryItemDto::getId).toList()
                .equals(List.of(ids)));
    }

    private ExportJob savedJob() {
        ArgumentCaptor<ExportJob> captor = ArgumentCaptor.forClass(ExportJob.class);
        verify(exportJobRepository).save(captor.capture());
        return captor.getValue();
    }

    private static Authentication caller(String authority) {
        return new UsernamePasswordAuthenticationToken(USER_ID, null, List.of(new SimpleGrantedAuthority(authority)));
    }

    private static void session(UUID organizationId, String roles) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", USER_ID);
        request.addHeader("X-User-Roles", roles);
        if (organizationId != null) {
            request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static ExportRequestDto request(UUID organizationId, ExportFormat format) {
        CourseSummaryItemDto course = CourseSummaryItemDto.builder()
                .id(COURSE_ID)
                .name("Programacion IV")
                .status("ACTIVE")
                .startDate(TODAY.minusDays(10))
                .endDate(TODAY.plusDays(60))
                .build();
        OrganizationSummaryFiltersDto summary = OrganizationSummaryFiltersDto.builder()
                .from(TODAY.minusDays(29))
                .to(TODAY)
                .courses(List.of(course))
                .build();
        return ExportRequestDto.builder()
                .exportType(ExportType.ORGANIZATION_SUMMARY)
                .format(format)
                .organizationId(organizationId)
                .organizationSummary(summary)
                .build();
    }
}
