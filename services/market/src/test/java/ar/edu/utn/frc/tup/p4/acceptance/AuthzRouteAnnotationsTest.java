package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.support.AuthzRoutes;
import ar.edu.utn.frc.tup.p4.support.AuthzRoutes.Route;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The annotations on the controllers are the table of section 3 of docs/identity-adoption-plan.md plus the rows of
 * the bids, the chests, the settlement recovery and the platform sales summary: each of the 58 routes resolves to a
 * handler that carries exactly the permission and the
 * legacy roles of its row and the service guard that goes with it, and no person route keeps a role check, except the
 * student bid withdrawal (question 19). It is also the stand-in for the catalogue check
 * of {@code authz.catalog-path} (question 11) until {@code permissions.json} reaches the service.
 */
@SpringBootTest
@DisplayName("The annotations on the controllers are the plan's endpoint -> role -> permission table")
class AuthzRouteAnnotationsTest {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    static Stream<Route> allRoutes() {
        return AuthzRoutes.all().stream();
    }

    private Method handlerOf(Route route) throws Exception {
        URI uri = URI.create(route.path());
        MockHttpServletRequest request = new MockHttpServletRequest(route.method().name(), uri.getPath());
        if (route.body() != null) {
            request.setContentType("application/json");
        }
        var chain = handlerMapping.getHandler(request);
        assertThat(chain).as("a handler for %s", route.label()).isNotNull();
        return ((HandlerMethod) chain.getHandler()).getMethod();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("allRoutes")
    @DisplayName("Each route carries the permission, the legacy roles and the guard of its row")
    void routeCarriesItsRow(Route route) throws Exception {
        Method handler = handlerOf(route);
        RequirePermission permission = AnnotatedElementUtils.findMergedAnnotation(handler, RequirePermission.class);
        PreAuthorize preAuthorize = AnnotatedElementUtils.findMergedAnnotation(handler, PreAuthorize.class);

        assertThat(preAuthorize).as("@PreAuthorize of %s", route.label()).isNotNull();
        if (route.permission() == null) {
            assertThat(permission).as("no permission covers %s yet", route.label()).isNull();
            assertThat(preAuthorize.value()).isEqualTo("hasRole('" + route.legacyRoles().get(0) + "')");
            return;
        }
        assertThat(permission).as("@RequirePermission of %s", route.label()).isNotNull();
        assertThat(permission.value()).isEqualTo(route.permission());
        assertThat(permission.legacyRoles()).containsExactlyInAnyOrderElementsOf(route.legacyRoles());
        assertThat(permission.sensitive()).as("no route here is a reversal, export or download").isFalse();
        assertThat(preAuthorize.value()).isEqualTo(
                route.acceptsService() ? ServiceCallerGuard.PRE_AUTHORIZE : ServiceCallerGuard.PERSONS_ONLY);
    }

    @Test
    @DisplayName("Only the routes of the table carry @RequirePermission, and none keeps a role check")
    void noOtherRouteIsAnnotated() throws Exception {
        Set<Method> tabled = new HashSet<>();
        for (Route route : AuthzRoutes.all()) {
            tabled.add(handlerOf(route));
        }
        List<Method> annotated = handlerMapping.getHandlerMethods().values().stream()
                .map(HandlerMethod::getMethod)
                .filter(method -> AnnotatedElementUtils.findMergedAnnotation(method, RequirePermission.class) != null)
                .toList();
        List<Method> roleChecked = handlerMapping.getHandlerMethods().values().stream()
                .map(HandlerMethod::getMethod)
                .filter(method -> {
                    PreAuthorize pre = AnnotatedElementUtils.findMergedAnnotation(method, PreAuthorize.class);
                    return pre != null && (pre.value().contains("hasAnyRole(") || "hasRole('STUDENT')".equals(pre.value()));
                }).toList();

        assertThat(annotated).hasSize(58).allMatch(tabled::contains);
        assertThat(roleChecked).isEmpty();
    }

    @Test
    @DisplayName("Every code of the plan is used by at least one route and every annotation uses a constant of it")
    void everyCodeIsUsedAndNoneIsInvented() throws Exception {
        List<String> used = handlerMapping.getHandlerMethods().values().stream()
                .map(HandlerMethod::getMethod)
                .map(method -> AnnotatedElementUtils.findMergedAnnotation(method, RequirePermission.class))
                .filter(java.util.Objects::nonNull)
                .map(RequirePermission::value)
                .distinct()
                .toList();

        assertThat(used).containsExactlyInAnyOrderElementsOf(MarketPermissions.ALL);
    }
}
