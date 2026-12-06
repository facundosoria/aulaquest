package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.reporting.controllers.AlertController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.AlertDeletionController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.AlertThresholdController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.ManualAlertController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.contracts.ReadContractController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic.ReportMetricController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.kpi.CsatKpiController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.kpi.CsatKpiExportController;
import ar.edu.utn.frc.tup.p4.reporting.controllers.panel.PlatformTeacherPanelController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Pins one permission code per develop role set: a code is never shared by routes whose develop rule differs.
 */
@Tag("security")
@Tag("unit")
@DisplayName("Backoffice permission codes are split per develop role set")
class PermissionSplitTest {

    private static Set<String> rolesOf(final Class<?> type, final String method, final String code) {
        for (final Method candidate : type.getDeclaredMethods()) {
            final RequirePermission rule = candidate.getAnnotation(RequirePermission.class);
            if (candidate.getName().equals(method) && rule != null) {
                assertEquals(code, rule.value(), type.getSimpleName() + "." + method);
                return new TreeSet<>(Arrays.asList(rule.legacyRoles()));
            }
        }
        assertNotNull(null, "no rule on " + type.getSimpleName() + "." + method);
        return Set.of();
    }

    @Test
    @DisplayName("alerts.read and alerts.write keep ADMIN and PROFESSOR; resolve, evaluate, delete and thresholds are ADMIN only")
    void alerts() {
        final Set<String> adminProfessor = Set.of("ADMIN", "PROFESSOR");
        assertEquals(adminProfessor, rolesOf(AlertController.class, "getAlerts", BackofficePermissions.ALERTS_READ));
        assertEquals(adminProfessor, rolesOf(AlertController.class, "notifyAlert", BackofficePermissions.ALERTS_WRITE));
        assertEquals(adminProfessor,
                rolesOf(ManualAlertController.class, "createManualAlert", BackofficePermissions.ALERTS_WRITE));
        final Set<String> admin = Set.of("ADMIN");
        assertEquals(admin,
                rolesOf(AlertController.class, "resolveAlert", BackofficePermissions.ALERT_MANAGEMENT_WRITE));
        assertEquals(admin,
                rolesOf(AlertController.class, "evaluateThresholds", BackofficePermissions.ALERT_MANAGEMENT_WRITE));
        assertEquals(admin,
                rolesOf(AlertDeletionController.class, "deleteAlert", BackofficePermissions.ALERT_MANAGEMENT_WRITE));
        assertEquals(admin, rolesOf(AlertThresholdController.class, "createThreshold",
                BackofficePermissions.ALERT_MANAGEMENT_WRITE));
    }

    @Test
    @DisplayName("csat.read serves course KPIs to ADMIN and PROFESSOR; platform KPIs are ADMIN only")
    void csat() {
        assertEquals(Set.of("ADMIN", "PROFESSOR"),
                rolesOf(CsatKpiController.class, "getCourseKpis", BackofficePermissions.CSAT_READ));
        assertEquals(Set.of("ADMIN"),
                rolesOf(CsatKpiController.class, "getPlatformKpis", BackofficePermissions.CSAT_PLATFORM_READ));
        assertEquals(Set.of("ADMIN"), rolesOf(CsatKpiController.class, "getPlatformCoursePage",
                BackofficePermissions.CSAT_PLATFORM_READ));
        assertEquals(Set.of("ADMIN"), rolesOf(CsatKpiController.class, "getPlatformConsolidated",
                BackofficePermissions.CSAT_PLATFORM_READ));
    }

    @Test
    @DisplayName("the CSAT downloads are sensitive operations")
    void csatExportIsSensitive() {
        for (final String name : new String[] {"exportCourseKpis", "exportPlatformKpis"}) {
            final Method method = Arrays.stream(CsatKpiExportController.class.getDeclaredMethods())
                    .filter(candidate -> candidate.getName().equals(name)).findFirst().orElseThrow();
            assertEquals(true, method.getAnnotation(RequirePermission.class).sensitive(), name);
        }
    }

    @Test
    @DisplayName("the CSAT export answers to the same codes as the CSAT KPIs it downloads")
    void csatExport() {
        assertEquals(Set.of("ADMIN", "PROFESSOR"),
                rolesOf(CsatKpiExportController.class, "exportCourseKpis", BackofficePermissions.CSAT_READ));
        assertEquals(Set.of("ADMIN"), rolesOf(CsatKpiExportController.class, "exportPlatformKpis",
                BackofficePermissions.CSAT_PLATFORM_READ));
    }

    @Test
    @DisplayName("reports.read admits GESTOR while report data remains course scoped")
    void reportsRead_readRoles_includeGestor() {
        assertEquals(Set.of("ADMIN", "PROFESSOR", "GESTOR"),
                rolesOf(ReportMetricController.class, "listMetrics", BackofficePermissions.REPORTS_READ));
    }

    @Test
    @DisplayName("the teacher panel of every course of the organization is ADMIN only under org-reports.read")
    void platformTeacherPanel() {
        assertEquals(Set.of("ADMIN"), rolesOf(PlatformTeacherPanelController.class, "getPlatformTeacherPanel",
                BackofficePermissions.ORGANIZATION_REPORTS_READ));
    }

    @Test
    @DisplayName("report contracts are ADMIN only under their own code")
    void contracts() {
        for (final Method method : ReadContractController.class.getDeclaredMethods()) {
            final RequirePermission rule = method.getAnnotation(RequirePermission.class);
            if (rule != null) {
                assertEquals(BackofficePermissions.REPORT_CONTRACTS_READ, rule.value());
                assertEquals(Set.of("ADMIN"), new TreeSet<>(Arrays.asList(rule.legacyRoles())));
            }
        }
    }
}
