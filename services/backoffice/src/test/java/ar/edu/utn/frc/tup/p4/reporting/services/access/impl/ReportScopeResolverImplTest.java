package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.CourseOrganizationRegistrar;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the report scope resolution by role (#311, HU12 CA1/CA3/CA4).
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Report scope resolution")
class ReportScopeResolverImplTest {

    private static final String COURSE_A = "CURS-2W2";
    private static final String TEACHER = "prof-1";
    private static final UUID ORGANIZATION_A = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID ORGANIZATION_B = UUID.fromString("20000000-0000-4000-8000-000000000002");

    @Mock
    private TeacherMembershipPort teacherMembershipPort;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private CourseOrganizationRepository courseOrganizationRepository;

    @Mock
    private CourseOrganizationRegistrar courseOrganizationRegistrar;

    @Mock
    private PermissionEvaluator permissionEvaluator;

    private final AuthzProperties authzProperties = new AuthzProperties();

    private ReportScopeResolverImpl resolver;

    @BeforeEach
    void setUp() {
        authzProperties.getHeaders().setPrincipalType("X-Principal-Type");
        authzProperties.getHeaders().setUserId("X-User-Id");
        authzProperties.getHeaders().setOrganizationId(OrganizationContext.ORGANIZATION_HEADER);
        authzProperties.getHeaders().setRoles("X-User-Roles");
        resolver = new ReportScopeResolverImpl(teacherMembershipPort, tenantContext, courseOrganizationRepository,
                courseOrganizationRegistrar, permissionEvaluator, authzProperties);
        SecurityContextHolder.clearContext();
        setOrganizationContext(null);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private static void signIn(String userId, String... roles) {
        List<SimpleGrantedAuthority> authorities = Arrays.stream(roles)
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(userId, null, authorities));
    }

    @Test
    @DisplayName("Platform ADMIN cannot read organization reports without an organization context")
    void resolve_platformAdminWithoutCourse_throwsNotFound() {
        // GIVEN
        signIn("admin-1", "ADMIN");

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> resolver.resolve(null));
        assertEquals(404, exception.getStatusCode().value());
        verifyNoInteractions(teacherMembershipPort, tenantContext, courseOrganizationRepository);
    }

    @Test
    @DisplayName("Platform ADMIN cannot read organization reports without an organization context")
    void resolve_platformAdminWithCourse_throwsNotFound() {
        // GIVEN
        signIn("admin-1", "ADMIN");

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> resolver.resolve("  " + COURSE_A + " "));
        assertEquals(404, exception.getStatusCode().value());
        verifyNoInteractions(tenantContext, courseOrganizationRepository);
    }

    @Test
    @DisplayName("An organization ADMIN gets that organization's course scope")
    void resolve_organizationAdminWithCourse_returnsThatCourse() {
        // GIVEN
        signIn("admin-1", "ADMIN");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));

        // WHEN
        ReportScope scope = resolver.resolve("  " + COURSE_A + " ");

        // THEN
        assertEquals(ReportScope.forCourse(COURSE_A, ORGANIZATION_A), scope);
        verify(tenantContext).apply(ReportScope.forCourse(COURSE_A, ORGANIZATION_A));
    }

    @Test
    @DisplayName("An organization ADMIN without a course gets the organization scope")
    void resolve_organizationAdminWithoutCourse_returnsOrganizationScope() {
        // GIVEN
        signIn("admin-1", "ADMIN");
        setOrganizationContext(ORGANIZATION_A);

        // WHEN
        ReportScope scope = resolver.resolve(null);

        // THEN
        assertEquals(ReportScope.forOrganization(ORGANIZATION_A), scope);
        verify(tenantContext).apply(ReportScope.forOrganization(ORGANIZATION_A));
    }

    @Test
    @DisplayName("A GESTOR does not get organization-wide reports, as in develop (ADMIN_OR_PROFESSOR)")
    void resolve_gestorWithoutCourse_isDenied() {
        // GIVEN
        signIn("manager-1", "GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        // The evaluator decides like the starter does while it is off: by the legacy roles of the code.
        doAnswer(invocation -> {
            String[] legacyRoles = invocation.getArgument(2);
            if (BackofficePermissions.ORGANIZATION_REPORTS_READ.equals(invocation.getArgument(1))
                    && Arrays.stream(legacyRoles).noneMatch("GESTOR"::equals)) {
                throw new PermissionDeniedException();
            }
            return null;
        }).when(permissionEvaluator).require(any(), anyString(), any());

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve(null));
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("An organization ADMIN receives 404 for a course owned by another organization")
    void resolve_adminForeignOrganizationCourse_throwsNotFound() {
        // GIVEN
        signIn("admin-1", "ADMIN");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_B)));

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> resolver.resolve(COURSE_A));
        assertEquals(404, exception.getStatusCode().value());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A professor of the course gets that course only (CA1)")
    void resolve_professorMember_returnsTheCourse() {
        // GIVEN
        denyOrganizationReports();
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));
        signIn(TEACHER, "PROFESSOR");
        when(teacherMembershipPort.isMember(COURSE_A, TEACHER, ORGANIZATION_A.toString())).thenReturn(true);

        // WHEN
        ReportScope scope = resolver.resolve(COURSE_A);

        // THEN
        assertEquals(ReportScope.forCourse(COURSE_A, ORGANIZATION_A), scope);
        verify(tenantContext).apply(ReportScope.forCourse(COURSE_A, ORGANIZATION_A));
    }

    @Test
    @DisplayName("A professor asking for a foreign course gets 403 and no scope is applied (CA3)")
    void resolve_professorNotMember_throwsAccessDenied() {
        // GIVEN
        denyOrganizationReports();
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById("CURS-2W3")).thenReturn(Optional.of(course(ORGANIZATION_A)));
        signIn(TEACHER, "PROFESSOR");
        when(teacherMembershipPort.isMember("CURS-2W3", TEACHER, ORGANIZATION_A.toString())).thenReturn(false);

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve("CURS-2W3"));
        verify(tenantContext, never()).apply(any());
        verifyNoInteractions(courseOrganizationRegistrar);
    }

    @Test
    @DisplayName("A professor of a course the Backoffice has not learned yet registers it and gets its scope")
    void resolve_professorOfUnregisteredCourse_registersTheCourseAndReturnsIt() {
        // GIVEN: no Courses event announced the course, but T02 confirms the teaching membership
        denyOrganizationReports();
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.empty());
        signIn(TEACHER, "PROFESSOR");
        when(teacherMembershipPort.isMember(COURSE_A, TEACHER, ORGANIZATION_A.toString())).thenReturn(true);
        when(courseOrganizationRegistrar.register(COURSE_A, ORGANIZATION_A)).thenReturn(true);

        // WHEN
        ReportScope scope = resolver.resolve(COURSE_A);

        // THEN
        assertEquals(ReportScope.forCourse(COURSE_A, ORGANIZATION_A), scope);
        verify(courseOrganizationRegistrar).register(COURSE_A, ORGANIZATION_A);
        verify(tenantContext).apply(ReportScope.forCourse(COURSE_A, ORGANIZATION_A));
    }

    @Test
    @DisplayName("A professor T02 does not confirm gets 404 for an unregistered course and registers nothing")
    void resolve_professorNotMemberOfUnregisteredCourse_throwsNotFoundWithoutRegistering() {
        // GIVEN
        denyOrganizationReports();
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.empty());
        signIn(TEACHER, "PROFESSOR");
        when(teacherMembershipPort.isMember(COURSE_A, TEACHER, ORGANIZATION_A.toString())).thenReturn(false);

        // WHEN / THEN: as before, a course the Backoffice does not know is a missing course
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> resolver.resolve(COURSE_A));
        assertEquals(404, exception.getStatusCode().value());
        verifyNoInteractions(courseOrganizationRegistrar, tenantContext);
    }

    @Test
    @DisplayName("An unregistered course another organization claimed in the meantime is a 404, with no scope")
    void resolve_unregisteredCourseTakenByAnotherOrganization_throwsNotFound() {
        // GIVEN: T02 confirms, but the registrar finds the course already owned by someone else
        denyOrganizationReports();
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.empty());
        signIn(TEACHER, "PROFESSOR");
        when(teacherMembershipPort.isMember(COURSE_A, TEACHER, ORGANIZATION_A.toString())).thenReturn(true);
        when(courseOrganizationRegistrar.register(COURSE_A, ORGANIZATION_A)).thenReturn(false);

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> resolver.resolve(COURSE_A));
        assertEquals(404, exception.getStatusCode().value());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("An organization ADMIN does not register courses: an unknown course stays a 404")
    void resolve_adminUnregisteredCourse_throwsNotFoundWithoutRegistering() {
        // GIVEN
        signIn("admin-1", "ADMIN");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.empty());

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> resolver.resolve(COURSE_A));
        assertEquals(404, exception.getStatusCode().value());
        verifyNoInteractions(courseOrganizationRegistrar, teacherMembershipPort);
    }

    @Test
    @DisplayName("A professor never gets the platform scope: asking without a course is 403 (CA4)")
    void resolve_professorWithoutCourse_throwsAccessDenied() {
        // GIVEN
        denyOrganizationReports();
        signIn(TEACHER, "PROFESSOR");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve(" "));
        verifyNoInteractions(teacherMembershipPort, tenantContext);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ALL", "all", " All "})
    @DisplayName("Nobody can ask for a course named like the ALL marker, not even ADMIN")
    void resolve_courseNamedLikeAllMarker_throwsAccessDenied(String requested) {
        // GIVEN
        signIn("admin-1", "ADMIN", "PROFESSOR");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve(requested));
        verifyNoInteractions(teacherMembershipPort, tenantContext);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "MS"})
    @DisplayName("A caller without the report permission gets 403")
    void resolve_otherRoles_throwsAccessDenied(String role) {
        // GIVEN
        signIn("someone", role);
        doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(), eq(BackofficePermissions.REPORTS_READ), any());

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve(COURSE_A));
        verify(teacherMembershipPort, never()).isMember(anyString(), anyString(), anyString());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A platform GESTOR that T02 lists in the course gets that course only")
    void resolve_gestorMemberOfCourse_returnsTheCourse() {
        // GIVEN
        decideByLegacyRoles("GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));
        signIn("manager-1", "GESTOR");
        when(teacherMembershipPort.isManager(COURSE_A, "manager-1", ORGANIZATION_A.toString())).thenReturn(true);

        // WHEN
        ReportScope scope = resolver.resolve(COURSE_A);

        // THEN
        assertEquals(ReportScope.forCourse(COURSE_A, ORGANIZATION_A), scope);
        verify(tenantContext).apply(ReportScope.forCourse(COURSE_A, ORGANIZATION_A));
    }

    @Test
    @DisplayName("A platform GESTOR that T02 does not list in the course gets 403 and no scope")
    void resolve_gestorNotMemberOfCourse_throwsAccessDenied() {
        // GIVEN
        decideByLegacyRoles("GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));
        signIn("manager-1", "GESTOR");
        when(teacherMembershipPort.isManager(COURSE_A, "manager-1", ORGANIZATION_A.toString())).thenReturn(false);

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve(COURSE_A));
        verify(tenantContext, never()).apply(any());
        verifyNoInteractions(courseOrganizationRegistrar);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "ALL", "all"})
    @DisplayName("GESTOR cannot request an empty or organization-wide course marker")
    void resolve_gestorOrganizationScope_throwsAccessDenied(String courseId) {
        // GIVEN
        signIn("manager-1", "GESTOR");
        setOrganizationContext(ORGANIZATION_A);

        // WHEN
        AccessDeniedException denied = assertThrows(AccessDeniedException.class, () -> resolver.resolve(courseId));

        // THEN
        assertEquals(ReportScopeResolverImpl.DENIED_MESSAGE, denied.getMessage());
        verifyNoInteractions(teacherMembershipPort, tenantContext, courseOrganizationRepository);
    }

    @Test
    @DisplayName("An organization-wide permission never bypasses the GESTOR assignment check")
    void resolve_gestorWithOrganizationGrant_returnsManagedCourseOnly() {
        // GIVEN the mock evaluator grants both report permissions
        signIn("manager-1", "GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));
        when(teacherMembershipPort.isManager(COURSE_A, "manager-1", ORGANIZATION_A.toString())).thenReturn(true);

        // WHEN
        ReportScope scope = resolver.resolve(COURSE_A);

        // THEN
        assertEquals(ReportScope.forCourse(COURSE_A, ORGANIZATION_A), scope);
        verify(permissionEvaluator, never()).require(any(), eq(BackofficePermissions.ORGANIZATION_REPORTS_READ), any());
        verify(teacherMembershipPort, never()).isMember(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A GESTOR who only teaches the course does not manage it")
    void resolve_gestorWithoutManagerAssignment_throwsAccessDenied() {
        // GIVEN
        signIn("manager-1", "GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));

        // WHEN
        AccessDeniedException denied = assertThrows(AccessDeniedException.class, () -> resolver.resolve(COURSE_A));

        // THEN
        assertEquals(ReportScopeResolverImpl.DENIED_MESSAGE, denied.getMessage());
        verify(teacherMembershipPort).isManager(COURSE_A, "manager-1", ORGANIZATION_A.toString());
        verify(teacherMembershipPort, never()).isMember(anyString(), anyString(), anyString());
        verifyNoInteractions(tenantContext);
    }

    @Test
    @DisplayName("A GESTOR needs a trusted organization even when a course is specified")
    void resolve_gestorWithoutOrganization_throwsAccessDenied() {
        // GIVEN
        signIn("manager-1", "GESTOR");

        // WHEN
        AccessDeniedException denied = assertThrows(AccessDeniedException.class, () -> resolver.resolve(COURSE_A));

        // THEN
        assertEquals(ReportScopeResolverImpl.DENIED_MESSAGE, denied.getMessage());
        verifyNoInteractions(teacherMembershipPort, tenantContext, courseOrganizationRepository);
    }

    @Test
    @DisplayName("A GESTOR cannot register or read a course from another organization")
    void resolve_gestorForeignOrganization_throwsNotFound() {
        // GIVEN
        signIn("manager-1", "GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_B)));

        // WHEN
        ResponseStatusException denied = assertThrows(ResponseStatusException.class, () -> resolver.resolve(COURSE_A));

        // THEN
        assertEquals(404, denied.getStatusCode().value());
        verifyNoInteractions(teacherMembershipPort, tenantContext, courseOrganizationRegistrar);
    }

    @Test
    @DisplayName("An unannounced course is registered only after T02 confirms its manager")
    void resolve_gestorUnannouncedManagedCourse_registersCourse() {
        // GIVEN
        signIn("manager-1", "GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        when(teacherMembershipPort.isManager(COURSE_A, "manager-1", ORGANIZATION_A.toString())).thenReturn(true);
        when(courseOrganizationRegistrar.register(COURSE_A, ORGANIZATION_A)).thenReturn(true);

        // WHEN
        ReportScope scope = resolver.resolve(COURSE_A);

        // THEN
        assertEquals(ReportScope.forCourse(COURSE_A, ORGANIZATION_A), scope);
        verify(courseOrganizationRegistrar).register(COURSE_A, ORGANIZATION_A);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "PROFESSOR"})
    @DisplayName("Existing ADMIN and PROFESSOR behavior takes precedence over an additional GESTOR role")
    void resolve_existingRoleWithGestor_preservesExistingScope(String role) {
        // GIVEN
        signIn("manager-1", role, "GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        if ("PROFESSOR".equals(role)) {
            denyOrganizationReports();
            when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));
            when(teacherMembershipPort.isMember(COURSE_A, "manager-1", ORGANIZATION_A.toString())).thenReturn(true);
        }

        // WHEN
        ReportScope scope = resolver.resolve("ADMIN".equals(role) ? null : COURSE_A);

        // THEN
        assertEquals("ADMIN".equals(role) ? ReportScope.forOrganization(ORGANIZATION_A)
                : ReportScope.forCourse(COURSE_A, ORGANIZATION_A), scope);
        verify(teacherMembershipPort, never()).isManager(anyString(), anyString(), anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "PROFESSOR", "GESTOR"})
    @DisplayName("Authorization-only resolution preserves role scopes without applying transaction-local RLS")
    void resolveUnapplied_authorizedRoles_returnsScopeWithoutApplyingIt(String role) {
        // GIVEN
        signIn("caller-1", role);
        setOrganizationContext(ORGANIZATION_A);
        if (!"ADMIN".equals(role)) {
            when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));
        }
        if ("PROFESSOR".equals(role)) {
            denyOrganizationReports();
            when(teacherMembershipPort.isMember(COURSE_A, "caller-1", ORGANIZATION_A.toString())).thenReturn(true);
        } else if ("GESTOR".equals(role)) {
            when(teacherMembershipPort.isManager(COURSE_A, "caller-1", ORGANIZATION_A.toString())).thenReturn(true);
        }

        // WHEN
        ReportScope scope = resolver.resolveUnapplied("ADMIN".equals(role) ? null : COURSE_A);

        // THEN
        assertEquals("ADMIN".equals(role) ? ReportScope.forOrganization(ORGANIZATION_A)
                : ReportScope.forCourse(COURSE_A, ORGANIZATION_A), scope);
        verifyNoInteractions(tenantContext);
    }

    @Test
    @DisplayName("Authorization-only resolution still denies a GESTOR without a management assignment")
    void resolveUnapplied_unmanagedCourse_deniesWithoutApplyingScope() {
        // GIVEN
        signIn("caller-1", "GESTOR");
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_A)));

        // WHEN
        AccessDeniedException denied = assertThrows(AccessDeniedException.class,
                () -> resolver.resolveUnapplied(COURSE_A));

        // THEN
        assertEquals(ReportScopeResolverImpl.DENIED_MESSAGE, denied.getMessage());
        verifyNoInteractions(tenantContext);
    }

    /**
     * Makes the evaluator decide like the starter does while it is off: the
     * caller passes only when the legacy roles of the code include its role.
     * @param role platform role of the caller
     */
    private void decideByLegacyRoles(String role) {
        doAnswer(invocation -> {
            String[] legacyRoles = invocation.getArgument(2);
            if (Arrays.stream(legacyRoles).noneMatch(role::equals)) {
                throw new PermissionDeniedException();
            }
            return null;
        }).when(permissionEvaluator).require(any(), anyString(), any());
    }

    private void denyOrganizationReports() {
        lenient().doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(), eq(BackofficePermissions.ORGANIZATION_REPORTS_READ), any());
    }

    @Test
    @DisplayName("A professor asking for a course of another organization gets 404, as a missing course")
    void resolve_professorForeignOrganizationCourse_throwsNotFound() {
        // GIVEN
        denyOrganizationReports();
        setOrganizationContext(ORGANIZATION_A);
        when(courseOrganizationRepository.findById(COURSE_A)).thenReturn(Optional.of(course(ORGANIZATION_B)));
        signIn(TEACHER, "PROFESSOR");

        // WHEN / THEN
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> resolver.resolve(COURSE_A));
        assertEquals(404, exception.getStatusCode().value());
        verifyNoInteractions(teacherMembershipPort, tenantContext);
    }

    private static void setOrganizationContext(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", "30000000-0000-4000-8000-000000000003");
        request.addHeader("X-User-Roles", "ADMIN, GESTOR, PROFESSOR");
        if (organizationId != null) {
            request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    @DisplayName("A caller without the report permission is denied before scope resolution")
    void resolve_withoutReportPermission_throwsAccessDenied() {
        // GIVEN
        signIn("admin-1", "ADMIN");
        setOrganizationContext(ORGANIZATION_A);
        doThrow(new PermissionDeniedException()).when(permissionEvaluator)
                .require(any(), anyString(), any());

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve(null));
        verifyNoInteractions(teacherMembershipPort, tenantContext, courseOrganizationRepository);
    }

    private static CourseOrganization course(UUID organizationId) {
        CourseOrganization course = new CourseOrganization();
        course.setCourseId(COURSE_A);
        course.setOrganizationId(organizationId);
        return course;
    }

    @Test
    @DisplayName("Without an authenticated caller the report is denied")
    void resolve_noAuthentication_throwsAccessDenied() {
        // GIVEN: empty security context

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve(COURSE_A));
        verifyNoInteractions(teacherMembershipPort, tenantContext);
    }

    @Test
    @DisplayName("An unauthenticated token is denied")
    void resolve_unauthenticatedToken_throwsAccessDenied() {
        // GIVEN
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.unauthenticated(TEACHER, null));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> resolver.resolve(COURSE_A));
        verifyNoInteractions(teacherMembershipPort, tenantContext);
    }
}
