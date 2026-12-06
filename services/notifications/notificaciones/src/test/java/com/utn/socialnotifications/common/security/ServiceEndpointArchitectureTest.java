package com.utn.socialnotifications.common.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import ar.edu.utn.frc.tup.p4.authz.ServiceEndpointArchitecture;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

/**
 * Checks that every route a service can reach declares its {@code serviceScopes}.
 *
 * <p>The named exceptions are service-only intakes that no person permission covers, so they cannot carry
 * {@code @RequirePermission}: they are authorized by the explicit scope authority in their
 * {@code @PreAuthorize}. Each exception must match a current mapping or the rule fails.</p>
 */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class ServiceEndpointArchitectureTest {

    private static final Map<String, String> SERVICE_ONLY_ROUTES = Map.of(
            "internal template render (scope notifications.render)",
            "POST /api/notifications/internal/render",
            "internal IA calibration: course projection (scope notifications.ia-calibration.write)",
            "POST /api/notifications/internal/ia/course-projection",
            "internal IA calibration: recalibration result (scope notifications.ia-calibration.write)",
            "POST /api/notifications/internal/ia/recalibration-result",
            "internal IA calibration: calibration status (scope notifications.ia-calibration.write)",
            "POST /api/notifications/internal/ia/calibration-status",
            "mail log by event (scope notifications.mail.read)",
            "GET /api/notifications/{serviceId}/mailing/logs/{eventId}",
            "mail bounce webhook (MAIL_BOUNCE_TOKEN filter or scope notifications.mail.read)",
            "POST /api/notifications/mailing/bounces");

    @Autowired
    private ApplicationContext context;

    @Test
    void serviceReachableRoutesDeclareAServiceScope() {
        assertDoesNotThrow(() -> ServiceEndpointArchitecture.assertServiceScopesDeclared(context,
                SERVICE_ONLY_ROUTES));
    }
}
