package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import ar.edu.utn.frc.tup.p4.reporting.mappers.ReportTemplateMapper;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ReportTemplateRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.CourseOrganizationRegistrar;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.access.impl.ReportScopeResolverImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPeriodResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Exercises template listing through the real course guard and report scope resolver. */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("GESTOR template course isolation")
class GestorReportTemplateScopeTest {

    private static final String OWNER = "839ebd60-e192-525e-bbe0-246d3034e8c2";
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID FOREIGN_ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");

    @Mock
    private PlatformTransactionManager transactionManager;
    @Mock
    private ReportTemplateRepository templates;
    @Mock
    private CourseOrganizationRepository courses;
    @Mock
    private TeacherMembershipPort memberships;
    @Mock
    private TenantContext tenantContext;
    @Mock
    private CourseOrganizationRegistrar registrar;
    @Mock
    private PermissionEvaluator permissions;
    @Mock
    private ReportTemplateMapper mapper;
    @Mock
    private ObjectProvider<ReportPeriodResolver> periodResolverProvider;

    @AfterEach
    void cleanUp() {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Only owned templates from managed courses are returned, excluding global and foreign courses")
    void list_gestorWithMixedTemplates_returnsOnlyManagedCourse() {
        // GIVEN the repository query remains bound to both organization and owner
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION.toString());
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", OWNER);
        request.addHeader("X-User-Roles", "GESTOR");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                OWNER, null, List.of(new SimpleGrantedAuthority("ROLE_GESTOR"))));
        ReportScopeResolverImpl resolver = new ReportScopeResolverImpl(memberships, tenantContext, courses,
                registrar, permissions, new AuthzProperties());
        ReportTemplateCourseGuard guard = new ReportTemplateCourseGuard(resolver, tenantContext);
        ReportTemplateServiceImpl service = new ReportTemplateServiceImpl(templates, guard, mapper,
                periodResolverProvider, transactionManager);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        ReportTemplate own = template(1L, "managed");
        ReportTemplate other = template(2L, "not-managed");
        ReportTemplate global = template(3L, null);
        ReportTemplate foreign = template(4L, "foreign");
        when(templates.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenReturn(List.of(own, other, global, foreign));
        when(courses.findById("managed")).thenReturn(Optional.of(course("managed", ORGANIZATION)));
        when(courses.findById("not-managed")).thenReturn(Optional.of(course("not-managed", ORGANIZATION)));
        when(courses.findById("foreign")).thenReturn(Optional.of(course("foreign", FOREIGN_ORGANIZATION)));
        when(memberships.isManager("managed", OWNER, ORGANIZATION.toString())).thenReturn(true);
        ReportTemplateDto expected = ReportTemplateDto.builder().id(1L).courseId("managed").build();
        when(mapper.toDto(own)).thenReturn(expected);

        // WHEN
        List<ReportTemplateDto> result = service.list(OWNER);

        // THEN
        assertEquals(List.of(expected), result);
        verify(templates, times(2)).findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER);
        verify(mapper, never()).toDto(other);
        verify(mapper, never()).toDto(global);
        verify(mapper, never()).toDto(foreign);
        verify(memberships, never()).isManager("foreign", OWNER, ORGANIZATION.toString());
    }

    private static ReportTemplate template(long id, String courseId) {
        ReportTemplate template = new ReportTemplate();
        template.setId(id);
        template.setOwnerId(OWNER);
        template.setOrganizationId(ORGANIZATION);
        template.setCourseId(courseId);
        return template;
    }

    private static CourseOrganization course(String id, UUID organizationId) {
        CourseOrganization course = new CourseOrganization();
        course.setCourseId(id);
        course.setOrganizationId(organizationId);
        return course;
    }
}
