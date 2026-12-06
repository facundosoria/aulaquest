package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.PlatformResource;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.security.access.expression.ExpressionUtils;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.util.SimpleMethodInvocation;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Person/M2M/legacy authorization matrix of the organization Git controller.
 * The person routes keep the permission identifier and reject service
 * credentials locally; the resolver accepts only the exact M2M scope.
 */
@Tag("security")
@Tag("unit")
@DisplayName("Authorization matrix of GitIntegrationController")
class GitIntegrationControllerSecurityTest {

    /** Removed singleton scope; it must not authorize the resolver. */
    private static final String OLD_SCOPE = "backoffice.git.global-repository.read";

    /** Exact organization scope of the resolver. */
    private static final String NEW_SCOPE = "backoffice.git.organization-repository.read";

    /** Same expression handler that method security uses at runtime. */
    private final DefaultMethodSecurityExpressionHandler expressionHandler =
            new DefaultMethodSecurityExpressionHandler();

    @Test
    @DisplayName("The controller is no longer a platform-only resource")
    void controller_isNotPlatformOnly() {
        assertNull(AnnotatedElementUtils.findMergedAnnotation(GitIntegrationController.class, PlatformResource.class));
    }

    @Test
    @DisplayName("POST, GET and PUT keep the organization permission and reject every service shape")
    void personRoutes_keepOrganizationPermissionAndRejectServices() throws NoSuchMethodException {
        // GIVEN
        List<Method> personRoutes = List.of(
                route("startInstallation"), route("find"), route("update"));

        // WHEN / THEN
        for (Method route : personRoutes) {
            PreAuthorize preAuthorize = AnnotatedElementUtils.findMergedAnnotation(route, PreAuthorize.class);
            RequirePermission permission = AnnotatedElementUtils.findMergedAnnotation(route, RequirePermission.class);
            assertNotNull(preAuthorize, route.getName());
            assertEquals(SecurityExpressions.PERSONS_ONLY, preAuthorize.value(), route.getName());
            assertNotNull(permission, route.getName());
            assertEquals(BackofficePermissions.GIT_WRITE, permission.value(), route.getName());
            assertArrayEquals(new String[] {"ADMIN"}, permission.legacyRoles(), route.getName());
            for (List<String> serviceAuthorities : List.<List<String>>of(
                    List.of(), List.of("ROLE_MS"), List.of("ROLE_MS", NEW_SCOPE), List.of(NEW_SCOPE))) {
                assertFalse(evaluate(SecurityExpressions.PERSONS_ONLY, serviceAuthorities), route.getName());
            }
            assertTrue(evaluate(SecurityExpressions.PERSONS_ONLY, List.of("ROLE_ADMIN")), route.getName());
        }
    }

    @Test
    @DisplayName("The resolver accepts only ROLE_MS with the exact new scope")
    void resolver_acceptsOnlyServiceWithExactScope() throws NoSuchMethodException {
        // GIVEN
        Method resolver = route("resolve");
        PreAuthorize preAuthorize = AnnotatedElementUtils.findMergedAnnotation(resolver, PreAuthorize.class);

        // WHEN / THEN
        assertNotNull(preAuthorize);
        assertEquals(SecurityExpressions.GIT_ORGANIZATION_REPOSITORY_READER, preAuthorize.value());
        assertNull(AnnotatedElementUtils.findMergedAnnotation(resolver, RequirePermission.class));
        assertTrue(evaluate(preAuthorize.value(), List.of("ROLE_MS", NEW_SCOPE)));
        assertFalse(evaluate(preAuthorize.value(), List.of("ROLE_MS", OLD_SCOPE)));
        assertFalse(evaluate(preAuthorize.value(), List.of("ROLE_MS")));
        assertFalse(evaluate(preAuthorize.value(), List.of(NEW_SCOPE)));
        assertFalse(evaluate(preAuthorize.value(), List.of("ROLE_ADMIN", NEW_SCOPE)));
    }

    private Method route(String name) {
        return Arrays.stream(GitIntegrationController.class.getDeclaredMethods())
                .filter(method -> method.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing route " + name));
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
}
