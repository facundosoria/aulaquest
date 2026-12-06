package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.controllers.DevMockBankController;
import ar.edu.utn.frc.tup.p4.controllers.GatewayDiagnosticsController;
import ar.edu.utn.frc.tup.p4.controllers.JwksStatusController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * No route that serves a person can forget the organization: every handler of
 * Mercado outside the diagnostic, JWKS and dev controllers declares a
 * {@link CallerOrganization} parameter, so a person without
 * {@code X-Organization-Id} gets the 404 of an unknown route there.
 */
@SpringBootTest
@DisplayName("Every person route requires the caller organization")
class CallerOrganizationCoverageTest {

    /** Controllers whose routes serve no person of an organization. */
    private static final Set<Class<?>> WITHOUT_ORGANIZATION = Set.of(GatewayDiagnosticsController.class,
            JwksStatusController.class, DevMockBankController.class);

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    @DisplayName("each Mercado handler declares a CallerOrganization parameter, except the infrastructure ones")
    void everyPersonRouteDeclaresTheOrganization() {
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<RequestMappingInfo, HandlerMethod> route : handlerMapping.getHandlerMethods().entrySet()) {
            HandlerMethod handler = route.getValue();
            Class<?> controller = handler.getBeanType();
            if (!controller.getPackageName().equals("ar.edu.utn.frc.tup.p4.controllers")
                    || WITHOUT_ORGANIZATION.contains(controller)) {
                continue;
            }
            checked++;
            boolean declares = false;
            for (Parameter parameter : handler.getMethod().getParameters()) {
                declares |= parameter.isAnnotationPresent(CallerOrganization.class)
                        && UUID.class.equals(parameter.getType());
            }
            if (!declares) {
                missing.add(route.getKey() + " -> " + controller.getSimpleName() + "#" + handler.getMethod().getName());
            }
        }

        assertThat(checked).as("handlers checked").isGreaterThanOrEqualTo(30);
        assertThat(missing).as("routes without a CallerOrganization parameter").isEmpty();
    }
}
