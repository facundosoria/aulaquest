package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.CourseOrganizationRegistrar;
import ar.edu.utn.frc.tup.p4.reporting.services.access.impl.ReportScopeResolverImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.AlertThresholdAuditor;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.modelmapper.ModelMapper;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Authorization of the HU14 threshold administration below the HTTP layer
 * (14-T4, BDD scenario 3 without MockMvc): the service resolves the scope
 * with the real ReportScopeResolverImpl before any query, so only an ADMIN
 * reaches the repository. Only the T02 membership and the database scope
 * are mocks.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("HU14 threshold administration authorization in the service (14-T4)")
class AlertThresholdServiceAuthorizationTest {

    private static final String COURSE = "CURS-AUTH";

    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;

    /** Message of every denial of ReportScopeResolverImpl; it never says why. */
    private static final String DENIED_MESSAGE = "The report is not available for this course";

    @Mock
    private AlertThresholdRepository alertThresholdRepository;

    @Mock
    private AlertBreachTracker breachTracker;

    @Mock
    private AlertRepository alertRepository;

    @Mock
    private CourseOrganizationRepository courseOrganizationRepository;

    @Mock
    private TeacherMembershipPort teacherMembershipPort;

    @Mock
    private CourseOrganizationRegistrar courseOrganizationRegistrar;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private PermissionEvaluator permissionEvaluator;

    private final AuthzProperties authzProperties = new AuthzProperties();

    /** Audit boundary; authorization failures never reach it. */
    @Mock
    private AlertThresholdAuditor auditor;

    private AlertThresholdServiceImpl service;

    @BeforeEach
    void setUp() {
        RequestContextHolder.resetRequestAttributes();
        authzProperties.getHeaders().setPrincipalType("X-Principal-Type");
        authzProperties.getHeaders().setUserId("X-User-Id");
        authzProperties.getHeaders().setOrganizationId(OrganizationContext.ORGANIZATION_HEADER);
        authzProperties.getHeaders().setRoles("X-User-Roles");
        service = new AlertThresholdServiceImpl(alertThresholdRepository, alertRepository,
                courseOrganizationRepository,
                new ReportScopeResolverImpl(teacherMembershipPort, tenantContext, courseOrganizationRepository,
                        courseOrganizationRegistrar, permissionEvaluator, authzProperties),
                new ModelMapper(),
                new AlertThresholdValidator(),
                breachTracker, auditor);
        // The evaluator decides like the starter does while it is off: the legacy roles of the code.
        lenient().doAnswer(invocation -> {
            AuthzIdentity identity = invocation.getArgument(0);
            String[] legacyRoles = invocation.getArgument(2);
            if (BackofficePermissions.ORGANIZATION_REPORTS_READ.equals(invocation.getArgument(1))
                    && Arrays.stream(legacyRoles).noneMatch(identity.roles()::contains)) {
                throw new PermissionDeniedException();
            }
            return null;
        }).when(permissionEvaluator).require(any(), anyString(), any());
        // A professor of the course: even then, the administration is ADMIN only.
        lenient().when(teacherMembershipPort.isMember(COURSE, "usr-professor", ORGANIZATION_ID.toString()))
                .thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("A professor of the course cannot create a threshold, and nothing is read or written")
    void createThreshold_professorOfTheCourse_isDeniedBeforeAnyQuery() {
        // GIVEN
        authenticateAs("usr-professor", "ROLE_PROFESSOR");
        AlertThresholdRequestDto request = request();

        // WHEN
        Executable create = () -> service.createThreshold(request);

        // THEN
        AccessDeniedException denied = assertThrows(AccessDeniedException.class, create);
        assertEquals(DENIED_MESSAGE, denied.getMessage());
        verifyNoInteractions(alertThresholdRepository, alertRepository, tenantContext, auditor);
    }

    @Test
    @DisplayName("A student cannot list the thresholds of a course")
    void getThresholds_student_isDeniedBeforeAnyQuery() {
        // GIVEN
        authenticateAs("usr-student", "ROLE_STUDENT");

        // WHEN
        Executable list = () -> service.getThresholds(COURSE);

        // THEN
        assertDeniedBeforeAnyQuery(list);
    }

    @Test
    @DisplayName("A student cannot read a threshold")
    void getThresholdById_student_isDeniedBeforeAnyQuery() {
        // GIVEN
        authenticateAs("usr-student", "ROLE_STUDENT");
        UUID id = UUID.randomUUID();

        // WHEN
        Executable read = () -> service.getThresholdById(id);

        // THEN
        assertDeniedBeforeAnyQuery(read);
    }

    @Test
    @DisplayName("A student cannot edit a threshold")
    void updateThreshold_student_isDeniedBeforeAnyQuery() {
        // GIVEN
        authenticateAs("usr-student", "ROLE_STUDENT");
        UUID id = UUID.randomUUID();
        AlertThresholdRequestDto request = request();

        // WHEN
        Executable update = () -> service.updateThreshold(id, request);

        // THEN
        assertDeniedBeforeAnyQuery(update);
    }

    @Test
    @DisplayName("A student cannot delete a threshold")
    void deleteThreshold_student_isDeniedBeforeAnyQuery() {
        // GIVEN
        authenticateAs("usr-student", "ROLE_STUDENT");
        UUID id = UUID.randomUUID();

        // WHEN
        Executable delete = () -> service.deleteThreshold(id);

        // THEN
        assertDeniedBeforeAnyQuery(delete);
    }

    @Test
    @DisplayName("Without an authenticated caller every operation is denied")
    void createThreshold_noCaller_isDenied() {
        // GIVEN
        AlertThresholdRequestDto request = request();

        // WHEN
        Executable create = () -> service.createThreshold(request);

        // THEN
        assertDeniedBeforeAnyQuery(create);
    }

    @Test
    @DisplayName("An organization ADMIN gets their organization scope and reaches the repository")
    void createThreshold_admin_appliesOrganizationScopeAndSaves() {
        // GIVEN
        authenticateAs("usr-admin", "ROLE_ADMIN");
        when(courseOrganizationRepository.findById(COURSE)).thenReturn(Optional.of(course(ORGANIZATION_ID)));
        when(alertThresholdRepository.findByIndicatorAndCourseIdAndDeletedAtIsNull(AlertIndicator.FAILURE_RATE,
                COURSE)).thenReturn(Optional.empty());
        when(alertThresholdRepository.saveAndFlush(any(AlertThreshold.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        service.createThreshold(request());

        // THEN
        verify(tenantContext).apply(ReportScope.forOrganization(ORGANIZATION_ID));
        verify(alertThresholdRepository).saveAndFlush(any(AlertThreshold.class));
    }

    // The denial comes from the scope resolver, with its generic message, and
    // before any repository is read or the database scope is applied.
    private void assertDeniedBeforeAnyQuery(Executable operation) {
        AccessDeniedException denied = assertThrows(AccessDeniedException.class, operation);
        assertEquals(DENIED_MESSAGE, denied.getMessage());
        verifyNoInteractions(alertThresholdRepository, alertRepository, tenantContext, auditor);
    }

    private static void authenticateAs(String userId, String authority) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                userId, null, List.of(new SimpleGrantedAuthority(authority))));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", "30000000-0000-4000-8000-000000000003");
        request.addHeader("X-User-Roles", authority.replace("ROLE_", ""));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static CourseOrganization course(UUID organizationId) {
        CourseOrganization course = new CourseOrganization();
        course.setCourseId(COURSE);
        course.setOrganizationId(organizationId);
        return course;
    }

    private static AlertThresholdRequestDto request() {
        return AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .courseId(COURSE)
                .minValue(BigDecimal.ZERO)
                .maxValue(new BigDecimal("30"))
                .build();
    }
}
