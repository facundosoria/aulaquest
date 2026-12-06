package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertHistoryPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import io.swagger.v3.oas.annotations.Operation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.GetMapping;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins what the OpenAPI document says about the lists of alerts that have a paged version (#381, #382): the
 * unpaginated threshold list is deprecated and names its replacements with the permission each one needs,
 * its paged route is not deprecated, and the manual list stays as it was.
 */
@Tag("unit")
@DisplayName("OpenAPI of the alert lists")
class AlertListOpenApiTest {

    /** Route of the paged query that replaces the flat list for teachers. */
    private static final String PAGED_ROUTE = "/reports/alerts/paged";

    /** Route of the administrative history; it must not match {@link #PAGED_ROUTE}. */
    private static final String HISTORY_ROUTE_NOT_PAGED = "/reports/alerts/page(?!d)";

    private static Method handler(final Class<?> controller, final String name, final Class<?>... parameters)
            throws NoSuchMethodException {
        return controller.getMethod(name, parameters);
    }

    private static Operation operationOf(final Method handler) {
        return AnnotatedElementUtils.findMergedAnnotation(handler, Operation.class);
    }

    @Test
    @DisplayName("GET /reports/alerts is deprecated")
    void getAlerts_isDeprecated() throws NoSuchMethodException {
        // GIVEN the handler of the flat list
        final Method getAlerts = handler(AlertController.class, "getAlerts", AlertStatus.class, String.class);

        // WHEN the Swagger annotation is resolved the same way springdoc does
        final Operation operation = operationOf(getAlerts);

        // THEN it is marked as deprecated
        assertThat(operation).isNotNull();
        assertThat(operation.deprecated()).isTrue();
    }

    @Test
    @DisplayName("GET /reports/alerts names /paged and /page as separate routes, each with its permission")
    void getAlerts_namesEachReplacementWithItsPermission() throws NoSuchMethodException {
        // GIVEN the handler of the flat list
        final Method getAlerts = handler(AlertController.class, "getAlerts", AlertStatus.class, String.class);

        // WHEN the Swagger annotation is resolved
        final Operation operation = operationOf(getAlerts);

        // THEN /paged and /page are both named (/page is a prefix of /paged, so it is matched apart)
        assertThat(operation).isNotNull();
        assertThat(operation.description()).contains(PAGED_ROUTE, "backoffice.alerts.read");
        assertThat(operation.description()).containsPattern(HISTORY_ROUTE_NOT_PAGED);
        assertThat(operation.description()).contains("backoffice.alert-history.read");
    }

    @Test
    @DisplayName("the route the description names as the replacement is the one /paged maps")
    void getAlertsPage_mapsTheRouteTheDescriptionNames() throws NoSuchMethodException {
        // GIVEN the handler of the paged query and the history one
        final Method paged = handler(AlertController.class, "getAlertsPage", AlertQueryDto.class);
        final Method history = handler(AlertHistoryController.class, "alerts", AlertHistoryPageQueryDto.class);

        // WHEN their GET mappings are resolved
        final GetMapping pagedMapping = AnnotatedElementUtils.findMergedAnnotation(paged, GetMapping.class);
        final GetMapping historyMapping = AnnotatedElementUtils.findMergedAnnotation(history, GetMapping.class);

        // THEN each one maps the path the deprecated operation points to
        assertThat(pagedMapping).isNotNull();
        assertThat(pagedMapping.value()).containsExactly("/paged");
        assertThat(historyMapping).isNotNull();
        assertThat(historyMapping.value()).containsExactly("/page");
    }

    @Test
    @DisplayName("GET /reports/alerts/paged is not deprecated: it is the replacement")
    void getAlertsPage_isNotDeprecated() throws NoSuchMethodException {
        // GIVEN the handler of the paged query
        final Method paged = handler(AlertController.class, "getAlertsPage", AlertQueryDto.class);

        // WHEN the Swagger annotation is resolved
        final Operation operation = operationOf(paged);

        // THEN it is not marked as deprecated
        assertThat(operation).isNotNull();
        assertThat(operation.deprecated()).isFalse();
    }

    @Test
    @DisplayName("GET /reports/alerts/manual is not deprecated and points to its paged history")
    void getManualAlerts_isNotDeprecatedAndPointsToThePagedHistory() throws NoSuchMethodException {
        // GIVEN the handler of the manual list
        final Method manual = handler(ManualAlertController.class, "getManualAlerts", String.class);

        // WHEN the Swagger annotation is resolved
        final Operation operation = operationOf(manual);

        // THEN it stays as it was and names where its history is paged
        assertThat(operation).isNotNull();
        assertThat(operation.deprecated()).isFalse();
        assertThat(operation.description()).contains("/reports/alerts/manual/page");
    }
}
