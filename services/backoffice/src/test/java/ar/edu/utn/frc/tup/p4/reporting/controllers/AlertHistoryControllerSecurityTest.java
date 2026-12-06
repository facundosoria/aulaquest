package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertSummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertHistoryService;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Security tests for {@link AlertHistoryController}: the three reads are decided by the
 * {@code backoffice.alert-history.read} code, not by a class-level ADMIN role expression, so a GESTOR whose
 * pack holds the code is not turned away before the report scope resolver runs.
 */
@Tag("security")
@Tag("unit")
@SpringJUnitConfig(AlertHistoryControllerSecurityTest.TestConfig.class)
@DisplayName("Security tests for AlertHistoryController")
class AlertHistoryControllerSecurityTest {

    /**
     * Minimal test configuration enabling Spring method security.
     */
    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        AlertHistoryService alertHistoryService() {
            return Mockito.mock(AlertHistoryService.class);
        }

        @Bean
        AlertHistoryController alertHistoryController(final AlertHistoryService alertHistoryService) {
            return new AlertHistoryController(alertHistoryService);
        }
    }

    @Autowired
    private AlertHistoryController controller;

    @Autowired
    private AlertHistoryService history;

    @BeforeEach
    void resetMocks() {
        Mockito.reset(history);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    @Test
    @DisplayName("the three reads require backoffice.alert-history.read and the persons-only policy")
    void reads_declareAlertsRead() {
        // GIVEN
        final List<String> names = List.of("alerts", "manual", "summary");

        // WHEN / THEN
        assertNull(AlertHistoryController.class.getAnnotation(PreAuthorize.class));
        for (final Method method : AlertHistoryController.class.getDeclaredMethods()) {
            if (!names.contains(method.getName())) {
                continue;
            }
            final RequirePermission rule = method.getAnnotation(RequirePermission.class);
            assertNotNull(rule, method.getName());
            assertEquals(BackofficePermissions.ALERT_HISTORY_READ, rule.value(), method.getName());
            assertArrayEquals(new String[]{"ADMIN"}, rule.legacyRoles(), method.getName());
            assertEquals(SecurityExpressions.PERSONS_ONLY, method.getAnnotation(PreAuthorize.class).value(), method.getName());
        }
    }

    @Test
    @DisplayName("summary: ADMIN is authorized")
    void summary_admin_isAllowed() {
        // GIVEN
        GatewayIdentityTestSupport.authenticateWith("ROLE_ADMIN");
        when(history.summary()).thenReturn(new AlertSummaryDto(1, 2));

        // WHEN
        final AlertSummaryDto response = controller.summary();

        // THEN
        assertNotNull(response);
        verify(history).summary();
    }

    @Test
    @DisplayName("summary: STUDENT is rejected with PermissionDeniedException")
    void summary_student_isDenied() {
        // GIVEN
        GatewayIdentityTestSupport.authenticateWith("ROLE_STUDENT");

        // WHEN
        final Executable action = controller::summary;

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(history);
    }
}
