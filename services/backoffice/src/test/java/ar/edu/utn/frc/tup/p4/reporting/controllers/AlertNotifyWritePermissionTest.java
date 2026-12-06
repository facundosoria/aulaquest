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
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertNotificationRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertRequestDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Notifying students modifies the alert and sends notices, so with AUTHZ_MODE=on it is a write:
 * a person who only reads alerts is refused by the real permission evaluator.
 */
@Tag("security")
@Tag("unit")
@DisplayName("Notifying an alert requires backoffice.alerts.write")
class AlertNotifyWritePermissionTest {

    private static final UUID USER = UUID.fromString("839ebd60-e192-525e-bbe0-246d3034e8c2");

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static RequirePermission ruleOf(Class<?> controller, String method, Class<?>... parameters)
            throws NoSuchMethodException {
        Method route = controller.getMethod(method, parameters);
        RequirePermission rule = route.getAnnotation(RequirePermission.class);
        assertNotNull(rule);
        return rule;
    }

    private static PermissionEvaluator evaluatorGranting(Set<String> permissions) {
        AuthzProperties properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.ON);
        PermissionCache cache = new PermissionCache(
                userId -> new PermissionSnapshot(userId, ORGANIZATION, 1L, permissions),
                Clock.systemUTC(), properties.getCache());
        return new PermissionEvaluator(properties, cache, LegacyAuthorization.headerRoles(), new DecisionLogger());
    }

    private static AuthzIdentity professor() {
        return new AuthzIdentity(USER, ORGANIZATION, Set.of("PROFESSOR"), false, true, null, null, null);
    }

    @Test
    @DisplayName("notifyAlert declares alerts.write and keeps ADMIN and PROFESSOR as legacy roles")
    void notifyAlert_declaresAlertsWrite() throws NoSuchMethodException {
        // GIVEN / WHEN
        RequirePermission rule = ruleOf(AlertController.class, "notifyAlert", UUID.class,
                AlertNotificationRequestDto.class);

        // THEN
        assertEquals("backoffice.alerts.write", rule.value());
        assertEquals(Set.of("ADMIN", "PROFESSOR"), Set.of(rule.legacyRoles()));
    }

    @Test
    @DisplayName("createManualAlert declares alerts.write and keeps ADMIN and PROFESSOR as legacy roles")
    void createManualAlert_declaresAlertsWrite() throws NoSuchMethodException {
        // GIVEN / WHEN
        RequirePermission rule = ruleOf(ManualAlertController.class, "createManualAlert", String.class,
                ManualAlertRequestDto.class);

        // THEN
        assertEquals("backoffice.alerts.write", rule.value());
        assertEquals(Set.of("ADMIN", "PROFESSOR"), Set.of(rule.legacyRoles()));
    }

    @Test
    @DisplayName("ON mode: a reader of alerts and reports without alerts.write is refused on both mutations")
    void on_readerWithoutWrite_isRefused() throws NoSuchMethodException {
        // GIVEN
        PermissionEvaluator evaluator = evaluatorGranting(Set.of("backoffice.alerts.read", "backoffice.reports.read"));
        RequirePermission notify = ruleOf(AlertController.class, "notifyAlert", UUID.class,
                AlertNotificationRequestDto.class);
        RequirePermission manual = ruleOf(ManualAlertController.class, "createManualAlert", String.class,
                ManualAlertRequestDto.class);

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class,
                () -> evaluator.require(professor(), notify.value(), notify.legacyRoles()));
        assertThrows(PermissionDeniedException.class,
                () -> evaluator.require(professor(), manual.value(), manual.legacyRoles()));
    }

    @Test
    @DisplayName("ON mode: the holder of alerts.write is allowed on both mutations")
    void on_writeHolder_isAllowed() throws NoSuchMethodException {
        // GIVEN
        PermissionEvaluator evaluator = evaluatorGranting(Set.of("backoffice.alerts.write"));
        RequirePermission notify = ruleOf(AlertController.class, "notifyAlert", UUID.class,
                AlertNotificationRequestDto.class);
        RequirePermission manual = ruleOf(ManualAlertController.class, "createManualAlert", String.class,
                ManualAlertRequestDto.class);

        // WHEN / THEN
        assertDoesNotThrow(() -> evaluator.require(professor(), notify.value(), notify.legacyRoles()));
        assertDoesNotThrow(() -> evaluator.require(professor(), manual.value(), manual.legacyRoles()));
    }
}
