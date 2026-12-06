package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.administration.dtos.settings.UpdateSystemSettingRequestDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.security.access.expression.ExpressionUtils;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.util.SimpleMethodInvocation;

import java.util.Arrays;
import java.lang.reflect.Method;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Checks the declared authorization rule for every {@link SystemSettingController} endpoint.
 * Spring Security SpEL rules are evaluated with the real expression engine; permission rules
 * verify the exact permission and the legacy role list consumed by the shared advisor tests.
 *
 * <p>No Spring context on purpose: every {@code @SpringBootTest} shares one H2 database with
 * {@code create-drop}, and one more cached context made the cache evict a JPA context whose
 * shutdown dropped the reporting schema under the CSAT integration tests.
 */
@Tag("security")
@DisplayName("SystemSettingController roles")
class SystemSettingControllerSecurityTest {

    /** Same expression handler that method security uses at runtime. */
    private final DefaultMethodSecurityExpressionHandler expressionHandler =
            new DefaultMethodSecurityExpressionHandler();

    /**
     * Who may call each endpoint, with the Gateway roles.
     *
     * @return method name, granted role and expected decision
     */
    static Stream<Arguments> authorizationMatrix() {
        return Stream.of(
                Arguments.of("findAll", "ROLE_ADMIN", true),
                Arguments.of("findAll", "ROLE_PROFESSOR", true),
                Arguments.of("findAll", "ROLE_STUDENT", true),
                Arguments.of("findAll", "ROLE_GESTOR", true),
                Arguments.of("findAll", "ROLE_MS", true),
                Arguments.of("update", "ROLE_ADMIN", true),
                Arguments.of("update", "ROLE_PROFESSOR", false),
                Arguments.of("update", "ROLE_STUDENT", false),
                Arguments.of("update", "ROLE_GESTOR", false),
                Arguments.of("update", "ROLE_MS", false));
    }

    @ParameterizedTest(name = "{0} with {1} -> {2}")
    @MethodSource("authorizationMatrix")
    @DisplayName("GET is open to any authenticated caller and PUT only to ADMIN")
    void preAuthorize_gatewayRole_matchesMatrix(String methodName, String role, boolean expected)
            throws NoSuchMethodException {
        // GIVEN
        Authentication caller = UsernamePasswordAuthenticationToken.authenticated(
                "caller", null, AuthorityUtils.createAuthorityList(role));

        // WHEN
        boolean granted = isGranted(methodName, caller);

        // THEN
        assertEquals(expected, granted);
    }

    @Test
    @DisplayName("Neither endpoint lets an anonymous caller in")
    void preAuthorize_anonymousCaller_isRejected() throws NoSuchMethodException {
        // GIVEN
        Authentication anonymous = new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));

        // WHEN / THEN
        assertFalse(isGranted("findAll", anonymous));
        assertFalse(isGranted("update", anonymous));
    }

    private boolean isGranted(String methodName, Authentication caller) throws NoSuchMethodException {
        Method method = "update".equals(methodName)
                ? SystemSettingController.class.getMethod(
                        methodName, String.class, String.class, UpdateSystemSettingRequestDto.class)
                : SystemSettingController.class.getMethod(methodName);
        PreAuthorize rule = method.getAnnotation(PreAuthorize.class);
        boolean preAuthorizeGranted = true;
        if (rule != null) {
            EvaluationContext context = expressionHandler.createEvaluationContext(
                    () -> caller, new SimpleMethodInvocation(new Object(), method));
            Expression expression = expressionHandler.getExpressionParser().parseExpression(rule.value());
            preAuthorizeGranted = ExpressionUtils.evaluateAsBoolean(expression, context);
        }

        RequirePermission permissionRule = method.getAnnotation(RequirePermission.class);
        if (permissionRule == null) {
            return preAuthorizeGranted;
        }
        assertEquals(BackofficePermissions.SETTINGS_WRITE, permissionRule.value());
        boolean legacyRoleGranted = Arrays.stream(permissionRule.legacyRoles())
                .anyMatch(role -> caller.getAuthorities().stream()
                        .anyMatch(authority -> authority.getAuthority().equals("ROLE_" + role)));
        assertNotNull(rule, methodName + " must declare an authorization rule");
        return preAuthorizeGranted && legacyRoleGranted;
    }
}
