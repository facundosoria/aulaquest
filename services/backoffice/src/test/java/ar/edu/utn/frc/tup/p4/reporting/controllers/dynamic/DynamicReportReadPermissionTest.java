package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.lang.reflect.Method;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Pins read admission independently of the course checks performed by report services. */
@Tag("unit")
@DisplayName("Dynamic report read permission")
class DynamicReportReadPermissionTest {

    private static final UUID USER = UUID.fromString("839ebd60-e192-525e-bbe0-246d3034e8c2");
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static List<RequirePermission> readRules() {
        return List.of(ruleOf(ReportTemplateController.class, "list"),
                ruleOf(ReportMetricController.class, "listMetrics"), ruleOf(ReportRunController.class, "run"));
    }

    private static RequirePermission ruleOf(Class<?> controller, String name) {
        Method method = Arrays.stream(controller.getDeclaredMethods())
                .filter(candidate -> name.equals(candidate.getName())).findFirst().orElseThrow();
        return method.getAnnotation(RequirePermission.class);
    }

    private static PermissionEvaluator evaluator(AuthzProperties.Mode mode, Set<String> grants) {
        AuthzProperties properties = new AuthzProperties();
        properties.setMode(mode);
        PermissionCache cache = new PermissionCache(
                userId -> new PermissionSnapshot(userId, ORGANIZATION, 1L, grants),
                Clock.systemUTC(), properties.getCache());
        return new PermissionEvaluator(properties, cache, LegacyAuthorization.headerRoles(), new DecisionLogger());
    }

    private static AuthzIdentity caller(String role) {
        return new AuthzIdentity(USER, ORGANIZATION, Set.of(role), false, true, null, null, null);
    }

    @Test
    @DisplayName("Read routes and template management admit the GESTOR fallback; the rest keep ADMIN and PROFESSOR")
    void requirePermission_readAndTemplateRoutes_includeGestorFallback() {
        // GIVEN / WHEN
        List<RequirePermission> rules = readRules();

        // THEN
        for (RequirePermission rule : rules) {
            assertEquals(BackofficePermissions.REPORTS_READ, rule.value());
            assertEquals(Set.of("ADMIN", "PROFESSOR", "GESTOR"), Set.of(rule.legacyRoles()));
        }
        for (String method : List.of("create", "update", "delete", "updateFavorite")) {
            assertEquals(Set.of("ADMIN", "PROFESSOR", "GESTOR"),
                    Set.of(ruleOf(ReportTemplateController.class, method).legacyRoles()));
        }
    }

    @ParameterizedTest
    @EnumSource(value = AuthzProperties.Mode.class, names = {"OFF", "SHADOW"})
    @DisplayName("OFF and SHADOW admit GESTOR reads without an Identity grant")
    void requirePermission_legacyMode_allowsGestorReads(AuthzProperties.Mode mode) {
        // GIVEN
        PermissionEvaluator evaluator = evaluator(mode, Set.of());

        // WHEN / THEN
        for (RequirePermission rule : readRules()) {
            assertDoesNotThrow(() -> evaluator.require(caller("GESTOR"), rule.value(), rule.legacyRoles()));
            assertThrows(PermissionDeniedException.class,
                    () -> evaluator.require(caller("STUDENT"), rule.value(), rule.legacyRoles()));
        }
    }

    @Test
    @DisplayName("ON still requires the report grant; an organization-wide grant alone does not replace it")
    void requirePermission_onWithoutReportsGrant_deniesGestor() {
        // GIVEN
        PermissionEvaluator evaluator = evaluator(AuthzProperties.Mode.ON,
                Set.of(BackofficePermissions.ORGANIZATION_REPORTS_READ));

        // WHEN / THEN
        for (RequirePermission rule : readRules()) {
            assertThrows(PermissionDeniedException.class,
                    () -> evaluator.require(caller("GESTOR"), rule.value(), rule.legacyRoles()));
        }
    }

    @Test
    @DisplayName("ON admits a GESTOR with the report grant; course checks remain a separate requirement")
    void requirePermission_onWithReportsGrant_allowsGestor() {
        // GIVEN
        PermissionEvaluator evaluator = evaluator(AuthzProperties.Mode.ON, Set.of(BackofficePermissions.REPORTS_READ));

        // WHEN / THEN
        for (RequirePermission rule : readRules()) {
            assertDoesNotThrow(() -> evaluator.require(caller("GESTOR"), rule.value(), rule.legacyRoles()));
        }
    }
}
