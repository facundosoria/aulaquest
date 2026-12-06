package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.application.GitProxyAuthenticator;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequestValidator;
import ar.edu.utn.frc.tup.p4.assessment.git.web.GitProxyAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.web.RequestAttemptIdentityPort;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Wiring of the local Git proxy. The authentication filter is registered as a bean
 * and kept out of the servlet container, so it runs only where the security chain
 * places it (before the gateway identity filter) and never twice.
 */
@Configuration
@EnableConfigurationProperties(AssessmentGitProperties.class)
@SuppressWarnings("PMD.CommentSize")
public class GitProxyConfiguration {

    /**
     * Builds the strict Smart HTTP path validator.
     * @param privatePath configured private prefix of the routes
     * @return the validator
     */
    @Bean
    GitSmartRequestValidator gitSmartRequestValidator(@Value("${app.api.private-path}") String privatePath) {
        return new GitSmartRequestValidator(privatePath);
    }

    /**
     * Builds the filter that authenticates and authorizes a Git request.
     * @param validator the Smart HTTP path validator
     * @param authenticator the credential authenticator
     * @param assessment module configuration
     * @param clock time source
     * @param json writes the refusal answers
     * @param versions validates the public assessment contract version
     * @param identityPort reads the gateway-propagated assessment identity
     * @return the authentication filter
     */
    @Bean
    GitProxyAuthenticationFilter gitProxyAuthenticationFilter(GitSmartRequestValidator validator,
            GitProxyAuthenticator authenticator, AssessmentProperties assessment, Clock clock, JsonMapper json,
            ContractVersionPolicy versions, RequestAttemptIdentityPort identityPort) {
        return new GitProxyAuthenticationFilter(validator, authenticator, assessment, clock, json,
                versions, identityPort);
    }

    /**
     * Keeps the Git filter out of the servlet container: the security chain places
     * it exactly once.
     * @param filter the Git authentication filter
     * @return the disabled registration
     */
    @Bean
    FilterRegistrationBean<GitProxyAuthenticationFilter> gitProxyAuthenticationFilterRegistration(
            GitProxyAuthenticationFilter filter) {
        FilterRegistrationBean<GitProxyAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
