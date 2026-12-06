package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHistoryQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPeriodQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionMonitorQuery;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.lang.reflect.Method;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Tests that the endpoints of the ingestion monitor require backoffice.ingestion.read,
 * as IngestionReportController does: in legacy mode through the real advisor over a
 * minimal context, and with AUTHZ_MODE=on through the real permission evaluator.
 */
@Tag("security")
@SpringJUnitConfig(IngestionMonitorControllerSecurityTest.TestConfig.class)
class IngestionMonitorControllerSecurityTest {

    private static final UUID USER = UUID.fromString("839ebd60-e192-525e-bbe0-246d3034e8c2");

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Routes of the monitor, by method name. */
    private static final List<String> ROUTES = List.of("overview", "failures", "history", "event");

    /**
     * Minimal context: method security, the real authorization advisor, the controller and its mocked port.
     */
    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        IngestionMonitorQuery ingestionMonitorQuery() {
            return Mockito.mock(IngestionMonitorQuery.class);
        }

        @Bean
        IngestionMonitorController ingestionMonitorController(IngestionMonitorQuery ingestionMonitorQuery) {
            return new IngestionMonitorController(ingestionMonitorQuery);
        }
    }

    @Autowired
    private IngestionMonitorController controller;

    @Autowired
    private IngestionMonitorQuery ingestionMonitorQuery;

    @BeforeEach
    void resetMocks() {
        Mockito.reset(ingestionMonitorQuery);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    private static Method route(String name) {
        for (Method method : IngestionMonitorController.class.getMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new IllegalArgumentException("No route " + name);
    }

    private static PermissionEvaluator evaluatorGranting(Set<String> permissions) {
        AuthzProperties properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.ON);
        PermissionCache cache = new PermissionCache(
                userId -> new PermissionSnapshot(userId, ORGANIZATION, 1L, permissions),
                Clock.systemUTC(), properties.getCache());
        return new PermissionEvaluator(properties, cache, LegacyAuthorization.headerRoles(), new DecisionLogger());
    }

    private static AuthzIdentity personWith(String role) {
        return new AuthzIdentity(USER, ORGANIZATION, Set.of(role), false, true, null, null, null);
    }

    @Test
    @DisplayName("Every route admits persons only and declares ingestion.read with ADMIN as its legacy role")
    void routes_declarePersonsOnlyAndIngestionRead() {
        for (String name : ROUTES) {
            // GIVEN
            Method method = route(name);

            // WHEN
            PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
            RequirePermission rule = method.getAnnotation(RequirePermission.class);

            // THEN
            assertNotNull(preAuthorize, name);
            assertEquals(SecurityExpressions.PERSONS_ONLY, preAuthorize.value(), name);
            assertNotNull(rule, name);
            assertEquals("backoffice.ingestion.read", rule.value(), name);
            assertEquals(Set.of("ADMIN"), Set.of(rule.legacyRoles()), name);
        }
    }

    @Test
    @DisplayName("Legacy mode: ADMIN reads the overview, the failures, the history and an event")
    void endpoints_legacyAdmin_isAllowed() {
        // GIVEN
        GatewayIdentityTestSupport.authenticateWith("ROLE_ADMIN");
        UUID id = UUID.randomUUID();

        // WHEN
        controller.overview(new IngestionPeriodQueryDto());
        controller.failures(new IngestionFailureQueryDto());
        controller.history(new IngestionHistoryQueryDto());
        controller.event(id);

        // THEN
        verify(ingestionMonitorQuery).overview(any());
        verify(ingestionMonitorQuery).failures(any());
        verify(ingestionMonitorQuery).history(any());
        verify(ingestionMonitorQuery).event(id);
    }

    @Test
    @DisplayName("Legacy mode: PROFESSOR is refused by the permission rule on every endpoint")
    void endpoints_legacyProfessor_isDenied() {
        // GIVEN
        GatewayIdentityTestSupport.authenticateWith("ROLE_PROFESSOR");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.overview(new IngestionPeriodQueryDto()));
        assertThrows(PermissionDeniedException.class, () -> controller.failures(new IngestionFailureQueryDto()));
        assertThrows(PermissionDeniedException.class, () -> controller.history(new IngestionHistoryQueryDto()));
        assertThrows(PermissionDeniedException.class, () -> controller.event(UUID.randomUUID()));
        verifyNoInteractions(ingestionMonitorQuery);
    }

    @Test
    @DisplayName("ON mode: an ADMIN without ingestion.read is refused on every route")
    void routes_onAdminWithoutIngestionRead_isDenied() {
        // GIVEN
        PermissionEvaluator evaluator = evaluatorGranting(Set.of("backoffice.reports.read", "backoffice.alerts.read"));

        for (String name : ROUTES) {
            RequirePermission rule = route(name).getAnnotation(RequirePermission.class);

            // WHEN / THEN
            assertThrows(PermissionDeniedException.class,
                    () -> evaluator.require(personWith("ADMIN"), rule.value(), rule.legacyRoles()), name);
        }
    }

    @Test
    @DisplayName("ON mode: a person granted ingestion.read is allowed without depending on the ADMIN role")
    void routes_onHolderOfIngestionRead_isAllowed() {
        // GIVEN
        PermissionEvaluator evaluator = evaluatorGranting(Set.of("backoffice.ingestion.read"));

        for (String name : ROUTES) {
            RequirePermission rule = route(name).getAnnotation(RequirePermission.class);

            // WHEN / THEN
            assertDoesNotThrow(() -> evaluator.require(personWith("GESTOR"), rule.value(), rule.legacyRoles()), name);
        }
    }
}
