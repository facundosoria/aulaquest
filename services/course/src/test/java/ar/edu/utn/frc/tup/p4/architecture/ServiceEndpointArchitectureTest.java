package ar.edu.utn.frc.tup.p4.architecture;

import ar.edu.utn.frc.tup.p4.authz.ServiceEndpointArchitecture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/** Checks service scope declarations against the application's registered MVC routes. */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class ServiceEndpointArchitectureTest {

    /**
     * Gateway diagnostics: authenticated-only observability with no business permission to attach
     * serviceScopes to, so they are not part of the service-to-service surface (same criterion as the
     * market diagnostics route).
     */
    private static final Map<String, String> DIAGNOSTICS_ROUTES = Map.of(
            "gateway diagnostics, no business permission to scope", "GET /api/course/whoami",
            "gateway diagnostics, no business permission to scope (JWKS canary)",
            "GET /api/course/jwks-status");

    @Autowired
    private ApplicationContext context;

    @Test
    void serviceReachableRoutesDeclareAServiceScope() {
        assertDoesNotThrow(() -> ServiceEndpointArchitecture.assertServiceScopesDeclared(
                context, DIAGNOSTICS_ROUTES));
    }
}
