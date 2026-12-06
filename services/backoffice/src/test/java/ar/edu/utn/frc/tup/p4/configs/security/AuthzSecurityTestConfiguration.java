package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.configs.GatewayTrustProperties;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionAdvisor;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.test.context.TestConfiguration;

/** Supplies the real legacy authorization advisor to lightweight security test contexts. */
@TestConfiguration(proxyBeanMethods = false)
@EnableAspectJAutoProxy(proxyTargetClass = true)
public class AuthzSecurityTestConfiguration {

    /**
     * Creates default authorization properties, whose OFF mode exercises the configured legacy roles.
     *
     * @return default authorization properties
     */
    @Bean
    @Primary
    public AuthzProperties authzProperties() {
        return new AuthzProperties();
    }

    /**
     * Creates the production Gateway identity filter for lightweight web security contexts.
     *
     * @return the production Gateway identity filter with local test trust settings
     */
    @Bean
    public GatewayAuthenticationFilter gatewayAuthenticationFilter() {
        return new GatewayAuthenticationFilter(new GatewayTrustProperties());
    }

    /**
     * Prevents lightweight authorization tests from making remote permission lookups.
     *
     * @return a source that fails if a test unexpectedly leaves legacy authorization mode
     */
    @Bean
    public PermissionSource authzPermissionSource() {
        return userId -> {
            throw new IllegalStateException("Legacy authorization tests must not load remote permissions");
        };
    }

    /**
     * Creates the cache required by the production permission evaluator.
     *
     * @param permissionSource the guarded permission source
     * @param properties the authorization configuration
     * @return the permission cache
     */
    @Bean
    public PermissionCache authzPermissionCache(PermissionSource permissionSource, AuthzProperties properties) {
        return new PermissionCache(permissionSource, Clock.systemUTC(), properties.getCache());
    }

    /**
     * Creates the legacy Gateway-role evaluator used by the production advisor.
     *
     * @return the Gateway-role evaluator
     */
    @Bean
    public LegacyAuthorization authzLegacyAuthorization() {
        return LegacyAuthorization.headerRoles();
    }

    /**
     * Creates the production permission evaluator.
     *
     * @param properties the authorization configuration
     * @param cache the permission cache
     * @param legacyAuthorization the legacy Gateway-role evaluator
     * @param decisionLogger the authorization decision logger
     * @return the permission evaluator
     */
    @Bean
    public PermissionEvaluator authzPermissionEvaluator(
            AuthzProperties properties,
            PermissionCache cache,
            LegacyAuthorization legacyAuthorization,
            DecisionLogger decisionLogger) {
        return new PermissionEvaluator(properties, cache, legacyAuthorization, decisionLogger);
    }

    /**
     * Creates the production advisor that applies {@code @RequirePermission}.
     *
     * @param permissionEvaluator the permission evaluator
     * @param properties the authorization configuration
     * @return the authorization advisor
     */
    @Bean
    public PermissionAdvisor authzPermissionAdvisor(
            PermissionEvaluator permissionEvaluator,
            AuthzProperties properties) {
        return new PermissionAdvisor(permissionEvaluator, properties.getHeaders());
    }

    /**
     * Creates the production reader used by parameter controller expressions.
     *
     * @param permissionEvaluator the production permission evaluator
     * @param properties the authorization configuration
     * @return the parameter reader authorization bean
     */
    @Bean
    public ParameterReadAuthorization parameterReadAuthorization(
            PermissionEvaluator permissionEvaluator,
            AuthzProperties properties) {
        return new ParameterReadAuthorization(permissionEvaluator, properties);
    }

    /**
     * Creates a logger for the real permission evaluator.
     *
     * @return the decision logger
     */
    @Bean
    public DecisionLogger authzDecisionLogger() {
        return new DecisionLogger();
    }
}
