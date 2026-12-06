package ar.edu.utn.frc.tup.p4.community;

import ar.edu.utn.frc.tup.p4.community.support.AbstractRealClientsIntegrationTest;
import ar.edu.utn.frc.tup.p4.authz.ServiceEndpointArchitecture;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/** Checks service-reachable MVC routes against their explicit scope declarations. */
class ServiceEndpointArchitectureTest extends AbstractRealClientsIntegrationTest {

    private static final Map<String, String> SERVICE_ENDPOINT_EXCEPTIONS = Map.of(
            "gateway internal identity diagnostics", "GET /api/community/internal");

    @Autowired
    private ApplicationContext context;

    @Test
    void serviceReachableRoutesDeclareAServiceScope() {
        assertDoesNotThrow(() -> ServiceEndpointArchitecture.assertServiceScopesDeclared(
                context, SERVICE_ENDPOINT_EXCEPTIONS));
    }
}
