package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.ManualAlertService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Security tests for {@link ManualAlertController}: both endpoints use the catalogue
 * alert permissions, and the legacy roles keep the previous ADMIN or PROFESSOR access.
 */
@Tag("security")
@Tag("unit")
@SpringJUnitConfig(ManualAlertControllerSecurityTest.TestConfig.class)
@DisplayName("Security tests for ManualAlertController")
class ManualAlertControllerSecurityTest {

    private static final String COURSE = "CS-101";
    private static final String KEY = "key-1";

    /**
     * Minimal test configuration enabling Spring method security.
     */
    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        ManualAlertService manualAlertService() {
            return Mockito.mock(ManualAlertService.class);
        }

        @Bean
        ManualAlertController manualAlertController(final ManualAlertService manualAlertService) {
            return new ManualAlertController(manualAlertService);
        }
    }

    @Autowired
    private ManualAlertController controller;

    @Autowired
    private ManualAlertService manualAlertService;

    @BeforeEach
    void resetMocks() {
        Mockito.reset(manualAlertService);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    private void authenticateAs(final String role) {
        GatewayIdentityTestSupport.authenticateWith("ROLE_" + role);
    }

    private static ManualAlertRequestDto request() {
        return ManualAlertRequestDto.builder()
                .courseId(COURSE)
                .title("Retake")
                .message("The retake is on Monday.")
                .build();
    }

    @Test
    @DisplayName("createManualAlert requires backoffice.alerts.write and the persons-only policy")
    void createManualAlert_declaresAlertsRead() throws NoSuchMethodException {
        // GIVEN
        final Method method = ManualAlertController.class.getMethod(
                "createManualAlert", String.class, ManualAlertRequestDto.class);

        // WHEN
        final RequirePermission rule = method.getAnnotation(RequirePermission.class);

        // THEN
        assertNotNull(rule);
        assertEquals(BackofficePermissions.ALERTS_WRITE, rule.value());
        assertArrayEquals(new String[]{"ADMIN", "PROFESSOR"}, rule.legacyRoles());
        assertEquals(SecurityExpressions.PERSONS_ONLY, method.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    @DisplayName("getManualAlerts requires backoffice.alerts.read and the persons-only policy")
    void getManualAlerts_declaresAlertsRead() throws NoSuchMethodException {
        // GIVEN
        final Method method = ManualAlertController.class.getMethod("getManualAlerts", String.class);

        // WHEN
        final RequirePermission rule = method.getAnnotation(RequirePermission.class);

        // THEN
        assertNotNull(rule);
        assertEquals(BackofficePermissions.ALERTS_READ, rule.value());
        assertArrayEquals(new String[]{"ADMIN", "PROFESSOR"}, rule.legacyRoles());
        assertEquals(SecurityExpressions.PERSONS_ONLY, method.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    @DisplayName("createManualAlert: PROFESSOR is authorized and gets 201")
    void createManualAlert_professor_isAllowed() {
        // GIVEN
        authenticateAs("PROFESSOR");
        final ManualAlertResponseDto created = ManualAlertResponseDto.builder()
                .id(UUID.randomUUID())
                .courseId(COURSE)
                .build();
        when(manualAlertService.create(any(ManualAlertRequestDto.class), eq(KEY))).thenReturn(created);

        // WHEN
        final ResponseEntity<ManualAlertResponseDto> response = controller.createManualAlert(KEY, request());

        // THEN
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        verify(manualAlertService).create(any(ManualAlertRequestDto.class), eq(KEY));
    }

    @Test
    @DisplayName("createManualAlert: STUDENT is rejected with PermissionDeniedException")
    void createManualAlert_student_isDenied() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN
        final Executable action = () -> controller.createManualAlert(KEY, request());

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(manualAlertService);
    }

    @Test
    @DisplayName("getManualAlerts: ADMIN is authorized")
    void getManualAlerts_admin_isAllowed() {
        // GIVEN
        authenticateAs("ADMIN");
        when(manualAlertService.list(null)).thenReturn(List.of());

        // WHEN
        final List<ManualAlertResponseDto> response = controller.getManualAlerts(null);

        // THEN
        assertNotNull(response);
        verify(manualAlertService).list(null);
    }

    @Test
    @DisplayName("getManualAlerts: PROFESSOR is authorized; the course scope is left to the service")
    void getManualAlerts_professor_isAllowed() {
        // GIVEN
        authenticateAs("PROFESSOR");
        when(manualAlertService.list(COURSE)).thenReturn(List.of());

        // WHEN
        final List<ManualAlertResponseDto> response = controller.getManualAlerts(COURSE);

        // THEN
        assertNotNull(response);
        verify(manualAlertService).list(COURSE);
    }

    @Test
    @DisplayName("getManualAlerts: STUDENT is rejected with PermissionDeniedException")
    void getManualAlerts_student_isDenied() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN
        final Executable action = () -> controller.getManualAlerts(COURSE);

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(manualAlertService);
    }

    @Test
    @DisplayName("getManualAlerts: unauthenticated user is rejected")
    void getManualAlerts_anonymous_isDenied() {
        // GIVEN
        GatewayIdentityTestSupport.clear();

        // WHEN
        final Executable action = () -> controller.getManualAlerts(COURSE);

        // THEN
        assertThrows(Exception.class, action);
        verifyNoInteractions(manualAlertService);
    }
}
