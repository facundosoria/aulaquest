package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.authz.ServiceEndpointArchitecture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every route a service can reach declares the service scope it needs (authz starter 0.2.0, plan V4 section 3).
 * The starter's utility finds service-reachable routes by the literals of {@code @PreAuthorize}
 * ({@code hasRole('MS')}, {@code hasAuthority('scope')}); Mercado's routes that accept a service use the
 * {@link ServiceCallerGuard#PRE_AUTHORIZE} bean expression, which has no literal, so the second test enumerates
 * them by that expression. Without it the utility would pass even with no scope declared.
 */
@SpringBootTest
@DisplayName("Service endpoint architecture")
class ServiceEndpointArchitectureTest {

    /**
     * The 9 routes that accept a service next to the persons. The plan listed 11; develop removed the two
     * legacy PATCH routes that changed the status of an offer, so they no longer exist (merge with develop).
     */
    private static final int SERVICE_REACHABLE_ROUTES = 9;

    @Autowired
    private ApplicationContext context;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    @DisplayName("starter utility: no route reachable by a literal service role or scope lacks serviceScopes")
    void noLiteralServiceRouteLacksServiceScopes() {
        // The diagnostics route is service-only: it requires hasRole('MS') and hasAuthority('market.catalog.read')
        // itself and has no person permission to attach @RequirePermission to.
        ServiceEndpointArchitecture.assertServiceScopesDeclared(context,
                Map.of("service-only diagnostics, scope enforced by its own @PreAuthorize",
                        "GET /api/market/internal",
                        "service-only robot skin ownership, scope enforced by its own @PreAuthorize",
                        "GET /api/market/students/{studentId}/robot-skins"));
    }

    @Test
    @DisplayName("every route that accepts a service declares market.catalog.read, and no person-only route does")
    void routesThatAcceptAServiceDeclareTheirScope() {
        List<String> withoutScope = new ArrayList<>();
        List<String> personOnlyWithScope = new ArrayList<>();
        int serviceRoutes = 0;
        for (Map.Entry<RequestMappingInfo, HandlerMethod> route : handlerMapping.getHandlerMethods().entrySet()) {
            HandlerMethod handler = route.getValue();
            PreAuthorize preAuthorize = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(),
                    PreAuthorize.class);
            RequirePermission permission = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(),
                    RequirePermission.class);
            if (preAuthorize == null || permission == null) {
                continue;
            }
            String label = route.getKey() + " -> " + handler.getBeanType().getSimpleName() + "#"
                    + handler.getMethod().getName();
            if (ServiceCallerGuard.PRE_AUTHORIZE.equals(preAuthorize.value())) {
                serviceRoutes++;
                if (!List.of(permission.serviceScopes()).equals(List.of(MarketServiceScopes.CATALOG_READ))) {
                    withoutScope.add(label);
                }
            } else if (permission.serviceScopes().length > 0) {
                personOnlyWithScope.add(label);
            }
        }

        assertThat(serviceRoutes).as("routes that accept a service").isEqualTo(SERVICE_REACHABLE_ROUTES);
        assertThat(withoutScope).as("service routes without serviceScopes = market.catalog.read").isEmpty();
        assertThat(personOnlyWithScope).as("person-only routes must not declare service scopes").isEmpty();
    }
}
