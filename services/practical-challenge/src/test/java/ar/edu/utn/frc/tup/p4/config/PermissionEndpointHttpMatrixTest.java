package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Every permission-protected production handler runs through MVC, the real filter chain and starter.
 * Only application collaborators are replaced: their first call returns a test-only 204 marker.
 * This proves the HTTP permission gate, not downstream resource policy or deployed integration.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class PermissionEndpointHttpMatrixTest {
    static final String ID = "60000000-0000-4000-8000-000000000001";
    private static final UUID USER = UUID.fromString(ID);
    static final UUID ORGANIZATION = UUID.fromString("60000000-0000-4000-8000-000000000002");
    private final PermissionSource permissions = mock(PermissionSource.class);
    private final AtomicInteger boundaryCalls = new AtomicInteger();
    private GenericWebApplicationContext context;
    private MockMvc mvc;
    private List<Route> routes;

    record Route(RequestMappingInfo mapping, HandlerMethod handler, RequirePermission permission) {
        @Override
        public String toString() {
            return handler.getBeanType().getSimpleName() + "." + handler.getMethod().getName() + " " + mapping;
        }
    }

    @BeforeAll
    void startsRealHttpSecurityWithProductionControllers() throws Exception {
        context = new GenericWebApplicationContext(new MockServletContext());
        context.getEnvironment().setActiveProfiles("dev");
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("matrix", Map.of(
                "app.api.private-path", "/api/practical-challenge", "app.api.public-path", "/public",
                "app.assessment.mock.enabled", "true", "app.assessment.mock.in-memory-events", "true")));
        context.registerBean(PermissionSource.class, () -> permissions);
        new AnnotatedBeanDefinitionReader(context).register(WebConfiguration.class);
        // Activation conditions must not silently drop development-only permission handlers from the inventory.
        var scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(MetadataReader metadata) {
                return metadata.getAnnotationMetadata().hasAnnotation(RestController.class.getName());
            }
        };
        scanner.setEnvironment(context.getEnvironment());
        for (var candidate : scanner.findCandidateComponents("ar.edu.utn.frc.tup.p4")) {
            Class<?> controller = Class.forName(candidate.getBeanClassName());
            if (Arrays.stream(controller.getMethods()).anyMatch(method -> permission(method) != null)) {
                registerController(controller);
            }
        }
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        routes = context.getBean(RequestMappingHandlerMapping.class).getHandlerMethods().entrySet().stream()
                .filter(entry -> permission(entry.getValue().getMethod()) != null)
                .map(entry -> new Route(entry.getKey(), entry.getValue(), permission(entry.getValue().getMethod())))
                .sorted(java.util.Comparator.comparing(Route::toString)).toList();
        assertThat(routes).isNotEmpty();
        routes.forEach(route -> {
            assertThat(route.mapping().getPatternValues()).as("explicit path variants of %s", route).hasSize(1);
            assertThat(route.mapping().getMethodsCondition().getMethods()).as("explicit verbs of %s", route).hasSize(1);
        });
        java.nio.file.Files.write(java.nio.file.Path.of("target/permission-http-handlers.txt"),
                routes.stream().map(Route::toString).toList());
    }

    @Test
    void handlerInventoryCannotSilentlyLoseCoverage() throws Exception {
        try (var input = new ClassPathResource("authz/permission-http-handlers.txt").getInputStream()) {
            List<String> expected = new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
            assertThat(routes.stream().map(route -> route.handler().getBeanType().getSimpleName()
                    + "." + route.handler().getMethod().getName()).toList())
                    .doesNotHaveDuplicates().containsExactlyElementsOf(expected);
        }
    }

    @AfterAll
    void closesContext() {
        if (context != null) {
            context.close();
        }
    }

    @TestFactory
    Stream<DynamicTest> everyHandlerEnforcesItsPermissionThroughHttp() {
        return routes.stream().flatMap(route -> Stream.of(
                dynamicTest(route + " on granted", () -> exercise(route, AuthzProperties.Mode.ON, true, false)),
                dynamicTest(route + " on denied", () -> exercise(route, AuthzProperties.Mode.ON, false, true)),
                dynamicTest(route + " off legacy", () -> exercise(route, AuthzProperties.Mode.OFF, false, true)),
                dynamicTest(route + " shadow legacy", () -> exercise(route, AuthzProperties.Mode.SHADOW, false, true)),
                dynamicTest(route + " off wrong role", () -> exercise(route, AuthzProperties.Mode.OFF, true, false)),
                dynamicTest(route + " shadow wrong role", () -> exercise(route, AuthzProperties.Mode.SHADOW, true, false)),
                dynamicTest(route + " unauthenticated", () -> unauthenticated(route))));
    }

    @TestFactory
    Stream<DynamicTest> personBarriersRejectServiceAndAssessmentInEveryMode() {
        return routes.stream().filter(PermissionEndpointHttpMatrixTest::personOnly).flatMap(route ->
                Arrays.stream(AuthzProperties.Mode.values()).flatMap(mode -> Stream.of("service", "assessment")
                        .map(principal -> dynamicTest(route + " " + mode + " excludes " + principal,
                                () -> excluded(route, mode, principal)))));
    }

    @TestFactory
    Stream<DynamicTest> deliberateServiceHandlersRemainAvailableInEveryMode() {
        return routes.stream().filter(route -> !personOnly(route) && route.permission().serviceScopes().length > 0)
                .flatMap(route ->
                Arrays.stream(AuthzProperties.Mode.values()).map(mode -> dynamicTest(route + " " + mode + " service",
                        () -> serviceRead(route, mode))));
    }

    private void exercise(Route route, AuthzProperties.Mode mode, boolean granted, boolean legacyRole) throws Exception {
        context.getBean(AuthzProperties.class).setMode(mode);
        context.getBean(PermissionCache.class).invalidateAll();
        boundaryCalls.set(0);
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, ORGANIZATION, 1,
                granted ? Set.of(route.permission().value()) : Set.of()));
        String controller = route.handler().getBeanType().getSimpleName();
        String[] legacyRoles = route.permission().legacyRoles();
        boolean acceptedLegacyRole = legacyRole && legacyRoles.length > 0;
        String role = acceptedLegacyRole || (mode == AuthzProperties.Mode.ON && granted
                && Set.of("EvidenceErasureController", "CompositionMigrationController").contains(controller))
                ? legacyRoles.length > 0 ? legacyRoles[0] : "PROFESSOR" : "MEMBER";
        MvcResult result = mvc.perform(PermissionHttpRequests.request(route).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, ID).header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString())).andReturn();
        assertThat(result.getHandler()).as("routed handler").isInstanceOf(HandlerMethod.class);
        assertThat(((HandlerMethod) result.getHandler()).getMethod()).isEqualTo(route.handler().getMethod());
        boolean serviceOnly = legacyRoles.length == 0 && route.permission().serviceScopes().length > 0;
        int expected = (mode == AuthzProperties.Mode.ON ? granted && !serviceOnly : acceptedLegacyRole)
                ? 204 : 403;
        assertThat(result.getResponse().getStatus()).as("%s: %s", route, result.getResponse().getContentAsString())
                .isEqualTo(expected);
        assertThat(boundaryCalls.get()).as("application boundary of %s", route).isEqualTo(expected == 204 ? 1 : 0);
    }

    private void unauthenticated(Route route) throws Exception {
        boundaryCalls.set(0);
        clearInvocations(permissions);
        MvcResult result = mvc.perform(PermissionHttpRequests.request(route)).andReturn();
        assertThat(result.getResponse().getStatus()).as("%s", route).isEqualTo(401);
        assertThat(boundaryCalls.get()).isZero();
        verifyNoInteractions(permissions);
    }

    private void excluded(Route route, AuthzProperties.Mode mode, String principal) throws Exception {
        context.getBean(AuthzProperties.class).setMode(mode);
        boundaryCalls.set(0);
        clearInvocations(permissions);
        MvcResult result = mvc.perform(PermissionHttpRequests.request(route)
                .header(IdentityHeaders.PRINCIPAL_TYPE, principal).header(IdentityHeaders.USER_ID, ID)
                .header(IdentityHeaders.SERVICE_ID, "test-service").header(IdentityHeaders.ATTEMPT_ID, ID)
                .header(IdentityHeaders.SERVICE_SCOPES, "MS,PERSON,ROLE_PERSON,ADMIN,PROFESSOR,STUDENT")
                .header(IdentityHeaders.ASSESSMENT_SCOPES, "PERSON,ROLE_PERSON,ADMIN,PROFESSOR,STUDENT"))
                .andReturn();
        boolean assessmentOutsideItsRoute = "assessment".equals(principal)
                && route.mapping().getPatternValues().stream()
                        .noneMatch(path -> path.startsWith("/api/practical-challenge/assessment/"));
        assertThat(result.getResponse().getStatus()).as("%s", route).isEqualTo(assessmentOutsideItsRoute ? 401 : 403);
        assertThat(boundaryCalls.get()).isZero();
        verifyNoInteractions(permissions);
    }

    private void serviceRead(Route route, AuthzProperties.Mode mode) throws Exception {
        context.getBean(AuthzProperties.class).setMode(mode);
        boundaryCalls.set(0);
        clearInvocations(permissions);
        MvcResult result = mvc.perform(PermissionHttpRequests.request(route)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "service").header(IdentityHeaders.USER_ID, ID)
                .header(IdentityHeaders.SERVICE_ID, "test-service")
                .header(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString())
                .header(IdentityHeaders.SERVICE_SCOPES, serviceScopes(route)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).as("%s: %s", route, result.getResponse().getContentAsString())
                .isEqualTo(204);
        assertThat(boundaryCalls.get()).isEqualTo(1);
        verifyNoInteractions(permissions);
    }

    private static String serviceScopes(Route route) {
        String scopes = String.join(",", route.permission().serviceScopes());
        return scopes.isBlank() ? "MS" : "MS," + scopes;
    }

    private static boolean personOnly(Route route) {
        Method method = route.handler().getMethod();
        return method.isAnnotationPresent(RequirePerson.class)
                || method.getDeclaringClass().isAnnotationPresent(RequirePerson.class)
                || Set.of("EvidenceErasureController", "CompositionMigrationController")
                        .contains(method.getDeclaringClass().getSimpleName());
    }

    private <T> void registerController(Class<T> type) throws Exception {
        Constructor<?> constructor = type.getDeclaredConstructors()[0];
        List<Object> arguments = new ArrayList<>();
        for (Class<?> parameter : constructor.getParameterTypes()) {
            if (parameter == String.class) {
                arguments.add("/api/practical-challenge");
            } else if (parameter == boolean.class) {
                arguments.add(true);
            } else {
                arguments.add(mock(parameter, invocation -> {
                    if (invocation.getMethod().getDeclaringClass() == Object.class) {
                        return parameter.getSimpleName();
                    }
                    boundaryCalls.incrementAndGet();
                    throw new ApplicationBoundaryReached();
                }));
            }
        }
        T controller = type.cast(constructor.newInstance(arguments.toArray()));
        context.registerBean(type, () -> controller);
    }

    private static RequirePermission permission(Method method) {
        RequirePermission annotation = AnnotatedElementUtils.findMergedAnnotation(method, RequirePermission.class);
        return annotation != null ? annotation
                : AnnotatedElementUtils.findMergedAnnotation(method.getDeclaringClass(), RequirePermission.class);
    }

    static class ApplicationBoundaryReached extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    @RestControllerAdvice
    @Order(Ordered.HIGHEST_PRECEDENCE)
    static class BoundaryAdvice {
        @ExceptionHandler(ApplicationBoundaryReached.class)
        ResponseEntity<Void> reached() {
            return ResponseEntity.noContent().build();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, AuthzAutoConfiguration.class,
            OrganizationRequestFilter.class, GlobalExceptionHandler.class, BoundaryAdvice.class})
    static class WebConfiguration {
    }
}
