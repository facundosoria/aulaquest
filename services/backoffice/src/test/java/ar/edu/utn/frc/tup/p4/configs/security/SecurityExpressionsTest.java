package ar.edu.utn.frc.tup.p4.configs.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.security.access.expression.ExpressionUtils;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.util.SimpleMethodInvocation;

import java.lang.reflect.Method;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Evaluates the shared {@code @PreAuthorize} expressions with the real Spring Security SpEL
 * engine, using the authorities the Gateway authentication filter builds from the roles of the
 * Identity Gateway contract (ADMIN, GESTOR, PROFESSOR, STUDENT, MS) plus the legacy
 * SCOPE_READ_PARAMS and the bare platform scope backoffice.parameters.read.
 */
@DisplayName("Unit tests for the shared SecurityExpressions")
class SecurityExpressionsTest {

    /** Same expression handler that method security uses at runtime. */
    private final DefaultMethodSecurityExpressionHandler expressionHandler =
            new DefaultMethodSecurityExpressionHandler();

    /**
     * Authorization matrix: expression, granted authorities and expected decision.
     *
     * @return the cases of the matrix
     */
    static Stream<Arguments> authorizationMatrix() {
        return Stream.of(
                Arguments.of(SecurityExpressions.ADMIN, new String[] {"ROLE_ADMIN"}, true),
                Arguments.of(SecurityExpressions.ADMIN, new String[] {"ROLE_PROFESSOR"}, false),
                Arguments.of(SecurityExpressions.ADMIN, new String[] {"ROLE_GESTOR"}, false),
                Arguments.of(SecurityExpressions.ADMIN, new String[] {"ROLE_MS", "SCOPE_READ_PARAMS"}, false),
                Arguments.of(SecurityExpressions.ADMIN_OR_PROFESSOR, new String[] {"ROLE_ADMIN"}, true),
                Arguments.of(SecurityExpressions.ADMIN_OR_PROFESSOR, new String[] {"ROLE_PROFESSOR"}, true),
                Arguments.of(SecurityExpressions.ADMIN_OR_PROFESSOR, new String[] {"ROLE_STUDENT"}, false),
                Arguments.of(SecurityExpressions.ADMIN_OR_PROFESSOR, new String[] {"ROLE_GESTOR"}, false),
                Arguments.of(SecurityExpressions.ADMIN_OR_PROFESSOR, new String[] {"ROLE_PROFESOR"}, false),
                Arguments.of(SecurityExpressions.GIT_ORGANIZATION_REPOSITORY_READER,
                        new String[] {"ROLE_MS", "backoffice.git.organization-repository.read"}, true),
                Arguments.of(SecurityExpressions.GIT_ORGANIZATION_REPOSITORY_READER, new String[] {"ROLE_MS"}, false),
                Arguments.of(SecurityExpressions.GIT_ORGANIZATION_REPOSITORY_READER,
                        new String[] {"backoffice.git.organization-repository.read"}, false),
                Arguments.of(SecurityExpressions.GIT_ORGANIZATION_REPOSITORY_READER,
                        new String[] {"ROLE_MS", "backoffice.parameters.read"}, false),
                Arguments.of(SecurityExpressions.GIT_ORGANIZATION_REPOSITORY_READER,
                        new String[] {"ROLE_ADMIN", "backoffice.git.organization-repository.read"}, false),
                Arguments.of(SecurityExpressions.GIT_ORGANIZATION_REPOSITORY_READER,
                        new String[] {"ROLE_MS", "backoffice.git.global-repository.read"}, false),
                Arguments.of(SecurityExpressions.PARAMETER_READERS, new String[] {"ROLE_ADMIN"}, true),
                Arguments.of(SecurityExpressions.PARAMETER_READERS, new String[] {"ROLE_PROFESSOR"}, true),
                Arguments.of(SecurityExpressions.PARAMETER_READERS, new String[] {"ROLE_MS", "SCOPE_READ_PARAMS"}, true),
                Arguments.of(SecurityExpressions.PARAMETER_READERS, new String[] {"ROLE_MS"}, false),
                Arguments.of(SecurityExpressions.PARAMETER_READERS, new String[] {"SCOPE_READ_PARAMS"}, false),
                Arguments.of(SecurityExpressions.PARAMETER_READERS,
                        new String[] {"ROLE_MS", "backoffice.parameters.read"}, true),
                Arguments.of(SecurityExpressions.PARAMETER_READERS,
                        new String[] {"backoffice.parameters.read"}, false),
                Arguments.of(SecurityExpressions.PARAMETER_READERS,
                        new String[] {"ROLE_MS", "BACKOFFICE.PARAMETERS.READ"}, false),
                Arguments.of(SecurityExpressions.ADMIN,
                        new String[] {"ROLE_MS", "backoffice.parameters.read"}, false),
                Arguments.of(SecurityExpressions.PARAMETER_READERS, new String[] {"ROLE_STUDENT"}, false),
                Arguments.of(SecurityExpressions.PARAMETER_READERS, new String[] {"ROLE_GESTOR"}, false));
    }

    @ParameterizedTest(name = "{0} with {1} -> {2}")
    @MethodSource("authorizationMatrix")
    @DisplayName("Each expression grants exactly the roles and scopes of the plan matrix")
    void evaluate_withGatewayAuthorities_matchesAuthorizationMatrix(
            String expressionText, String[] authorities, boolean expected) throws NoSuchMethodException {
        // GIVEN
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                "caller", null, AuthorityUtils.createAuthorityList(authorities));
        Method anyMethod = Object.class.getMethod("toString");
        EvaluationContext context = expressionHandler.createEvaluationContext(
                () -> authentication, new SimpleMethodInvocation(new Object(), anyMethod));
        Expression expression = expressionHandler.getExpressionParser().parseExpression(expressionText);

        // WHEN
        boolean granted = ExpressionUtils.evaluateAsBoolean(expression, context);

        // THEN
        assertEquals(expected, granted);
    }
}
