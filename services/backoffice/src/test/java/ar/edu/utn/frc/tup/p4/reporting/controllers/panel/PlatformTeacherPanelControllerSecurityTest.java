package ar.edu.utn.frc.tup.p4.reporting.controllers.panel;

import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformTeacherPanelService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Security tests for {@link PlatformTeacherPanelController}: the panel of every course of the
 * organization uses the organization-wide report permission, the legacy role keeps it for the
 * administrator only, and a service token never reaches it.
 */
@Tag("security")
@Tag("unit")
@SpringJUnitConfig(PlatformTeacherPanelControllerSecurityTest.TestConfig.class)
class PlatformTeacherPanelControllerSecurityTest {

    /**
     * Minimal test configuration enabling Spring method security and the permission advisor.
     */
    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        PlatformTeacherPanelService platformTeacherPanelService() {
            return Mockito.mock(PlatformTeacherPanelService.class);
        }

        @Bean
        PlatformTeacherPanelController platformTeacherPanelController(
                PlatformTeacherPanelService platformTeacherPanelService) {
            return new PlatformTeacherPanelController(platformTeacherPanelService);
        }
    }

    @Autowired
    private PlatformTeacherPanelController controller;

    @Autowired
    private PlatformTeacherPanelService platformTeacherPanelService;

    @BeforeEach
    void resetMocks() {
        Mockito.reset(platformTeacherPanelService);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    private void authenticateAs(String role) {
        GatewayIdentityTestSupport.authenticateWith("ROLE_" + role);
    }

    @Test
    @DisplayName("getPlatformTeacherPanel requires backoffice.org-reports.read and the persons-only policy")
    void getPlatformTeacherPanel_declaresOrganizationReports() throws NoSuchMethodException {
        // GIVEN
        Method method = PlatformTeacherPanelController.class.getMethod("getPlatformTeacherPanel");

        // WHEN
        RequirePermission rule = method.getAnnotation(RequirePermission.class);

        // THEN
        assertNotNull(rule);
        assertEquals(BackofficePermissions.ORGANIZATION_REPORTS_READ, rule.value());
        assertArrayEquals(new String[]{"ADMIN"}, rule.legacyRoles());
        assertEquals(SecurityExpressions.PERSONS_ONLY, method.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    @DisplayName("getPlatformTeacherPanel - Given an ADMIN, then reads the panel of the platform")
    void getPlatformTeacherPanel_admin_isAllowed() {
        // GIVEN
        authenticateAs("ADMIN");
        when(platformTeacherPanelService.getPlatformPanel()).thenReturn(TeacherPanelResponseDto.builder().build());

        // WHEN
        ResponseEntity<TeacherPanelResponseDto> response = controller.getPlatformTeacherPanel();

        // THEN
        assertNotNull(response);
        verify(platformTeacherPanelService).getPlatformPanel();
    }

    @Test
    @DisplayName("getPlatformTeacherPanel - Given a PROFESSOR, then is denied: a professor only sees own courses")
    void getPlatformTeacherPanel_professor_isDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.getPlatformTeacherPanel());
        verifyNoInteractions(platformTeacherPanelService);
    }

    @Test
    @DisplayName("getPlatformTeacherPanel - Given a STUDENT, then is denied")
    void getPlatformTeacherPanel_student_isDenied() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.getPlatformTeacherPanel());
        verifyNoInteractions(platformTeacherPanelService);
    }

    @Test
    @DisplayName("getPlatformTeacherPanel - Given a service token, then the persons-only policy rejects it")
    void getPlatformTeacherPanel_serviceToken_isDenied() {
        // GIVEN
        GatewayIdentityTestSupport.authenticateWith("ROLE_MS");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.getPlatformTeacherPanel());
        verifyNoInteractions(platformTeacherPanelService);
    }

    @Test
    @DisplayName("getPlatformTeacherPanel - Given no authentication, then is rejected")
    void getPlatformTeacherPanel_unauthenticated_isRejected() {
        // GIVEN
        GatewayIdentityTestSupport.clear();

        // WHEN / THEN
        assertThrows(Exception.class, () -> controller.getPlatformTeacherPanel());
        verifyNoInteractions(platformTeacherPanelService);
    }
}
