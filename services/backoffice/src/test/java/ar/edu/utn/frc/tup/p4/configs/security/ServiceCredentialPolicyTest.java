package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.security.access.expression.ExpressionUtils;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.util.SimpleMethodInvocation;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * authz-starter 0.1.0 returns early from {@code @RequirePermission} for service identities, so
 * the permission annotation is no protection against a service credential. These tests pin the
 * rule that every route keeps an explicit local policy, and that the policy of every route that
 * a service may not call rejects each shape of service credential (with and without the MS role,
 * with and without the scopes the Gateway forwards) before the permission advisor is reached.
 */
@Tag("security")
@Tag("unit")
@DisplayName("Service credential policy of every Backoffice route")
class ServiceCredentialPolicyTest {

    /** Routes that are public by design (permitAll in the security chain). */
    private static final Set<String> PUBLIC_ROUTES = Set.of(
            "PingController#pong",
            "GitIntegrationCallbackController#callback");

    /** Routes with a deliberate service policy: the verified scope check. */
    private static final Set<String> SERVICE_ROUTES = Set.of(
            "ParameterController#findAll",
            "ParameterController#findByKey",
            "ParameterDefinitionController#getAllDefinitions",
            "ParameterDefinitionController#getCapabilities",
            "ParameterDefinitionController#getDefinitionByKey",
            "CourseParameterController#getCourseDefaults",
            "CourseParameterController#getCourseDefault",
            "CourseParameterController#validate",
            "SystemSettingController#findAll",
            "GitIntegrationController#resolve");

    private final DefaultMethodSecurityExpressionHandler expressionHandler =
            new DefaultMethodSecurityExpressionHandler();

    @Test
    @DisplayName("Every route declares a @PreAuthorize policy unless it is public by design")
    void everyRoute_declaresAnExplicitPolicy() {
        // GIVEN
        List<String> unprotected = new ArrayList<>();

        // WHEN
        for (Method route : routes()) {
            String id = route.getDeclaringClass().getSimpleName() + "#" + route.getName();
            if (!PUBLIC_ROUTES.contains(id) && policyOf(route) == null) {
                unprotected.add(id);
            }
        }

        // THEN
        assertEquals(List.of(), unprotected, "Routes without a @PreAuthorize: a service credential would reach them");
    }

    @Test
    @DisplayName("Routes guarded by @RequirePermission reject every service credential before the advisor")
    void permissionRoutes_rejectEveryServiceCredential() {
        // GIVEN
        List<List<String>> serviceShapes = List.of(
                List.of(),
                List.of("ROLE_MS"),
                List.of("backoffice.parameters.read"),
                List.of("ROLE_MS", "backoffice.parameters.read"),
                List.of("ROLE_MS", "SCOPE_READ_PARAMS"),
                List.of("ROLE_MS", "backoffice.git.organization-repository.read"));
        Set<String> failures = new TreeSet<>();

        // WHEN
        for (Method route : routes()) {
            String id = route.getDeclaringClass().getSimpleName() + "#" + route.getName();
            if (!hasPermissionRule(route) || SERVICE_ROUTES.contains(id)) {
                continue;
            }
            for (List<String> authorities : serviceShapes) {
                if (evaluate(policyOf(route), authorities)) {
                    failures.add(id + " admits " + authorities);
                }
            }
        }

        // THEN
        assertEquals(Set.of(), failures);
    }

    @Test
    @DisplayName("The routes of the services policy stay explicit and the persons policy still admits people")
    void personsPolicy_admitsEveryPersonRole() {
        // GIVEN / WHEN / THEN
        for (String role : List.of("ROLE_ADMIN", "ROLE_GESTOR", "ROLE_PROFESSOR", "ROLE_STUDENT")) {
            assertTrue(evaluate(SecurityExpressions.PERSONS_ONLY, List.of(role)), role);
        }
        assertFalse(evaluate(SecurityExpressions.PERSONS_ONLY, List.of("ROLE_MS")));
        assertFalse(evaluate(SecurityExpressions.PERSONS_ONLY, List.of()));
    }

    private boolean evaluate(String expressionText, List<String> authorities) {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                "caller", null, AuthorityUtils.createAuthorityList(authorities.toArray(String[]::new)));
        try {
            EvaluationContext context = expressionHandler.createEvaluationContext(
                    () -> authentication, new SimpleMethodInvocation(new Object(), Object.class.getMethod("toString")));
            Expression expression = expressionHandler.getExpressionParser().parseExpression(expressionText);
            return ExpressionUtils.evaluateAsBoolean(expression, context);
        } catch (NoSuchMethodException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static boolean hasPermissionRule(Method route) {
        return AnnotatedElementUtils.findMergedAnnotation(route, RequirePermission.class) != null
                || AnnotatedElementUtils.findMergedAnnotation(route.getDeclaringClass(), RequirePermission.class) != null;
    }

    private static String policyOf(Method route) {
        PreAuthorize onMethod = AnnotatedElementUtils.findMergedAnnotation(route, PreAuthorize.class);
        if (onMethod != null) {
            return onMethod.value();
        }
        PreAuthorize onClass = AnnotatedElementUtils.findMergedAnnotation(route.getDeclaringClass(), PreAuthorize.class);
        return onClass == null ? null : onClass.value();
    }

    private static List<Method> routes() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<Method> routes = new ArrayList<>();
        for (BeanDefinition definition : scanner.findCandidateComponents("ar.edu.utn.frc.tup.p4")) {
            Class<?> controller;
            try {
                controller = Class.forName(definition.getBeanClassName());
            } catch (ClassNotFoundException missing) {
                throw new IllegalStateException(missing);
            }
            if (controller.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) {
                continue;
            }
            for (Method method : controller.getDeclaredMethods()) {
                if (isRoute(method)) {
                    routes.add(method);
                }
            }
        }
        return routes;
    }

    private static boolean isRoute(Method method) {
        return AnnotatedElementUtils.hasAnnotation(method, GetMapping.class)
                || AnnotatedElementUtils.hasAnnotation(method, PostMapping.class)
                || AnnotatedElementUtils.hasAnnotation(method, PutMapping.class)
                || AnnotatedElementUtils.hasAnnotation(method, DeleteMapping.class)
                || AnnotatedElementUtils.hasAnnotation(method, PatchMapping.class)
                || AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class);
    }
}
